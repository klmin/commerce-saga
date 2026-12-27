import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { Card, CardContent, CardHeader, CardTitle } from "@commerce/ui/card";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router";

import {
  cancelOrder,
  getOrder,
  getOrderSaga,
  requestCancellation,
  type Order,
  type OrderCancellation,
  type OrderRefund,
} from "@/api/orders";
import { productNames } from "@/api/products";
import { OrderStatusBadge } from "@/components/order-status-badge";
import { CheckoutPanel } from "@/components/checkout-panel";
import { ProcessingNotice, type Processing } from "@/components/processing-notice";
import { LoadError, Page } from "@commerce/ui/page";
import { SagaStepList, SagaTimeline } from "@/components/saga-progress";
import { ToneBadge } from "@/components/tone-badge";
import { OrderDetailSkeleton } from "@commerce/ui/skeletons";
import { ApiError } from "@commerce/bff/api";
import { formatHourMinute, formatTime, orderTitle } from "@/lib/orders/format";
import {
  canReturnItems,
  hasCancellationInProgress,
  isReturnWindowOver,
  refundableAmount,
  refundPreview,
  remainingLines,
} from "@/lib/orders/cancellation";
import {
  awaitingRefundNews,
  cancellationView,
  isRefunding,
  refundView,
  wholeRefund,
} from "@/lib/orders/refund";
import {
  awaitingPayment,
  canCancel,
  cancelReasonText,
  failureMessage,
  isFinished,
  sagaStateLabel,
  sagaSteps,
} from "@/lib/orders/saga-view";
import { productName, reviewUrl, won, type ProductId } from "@/lib/products";

import { NotFoundPage } from "./not-found-page";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const INTERVAL_MS = 1_000;
// 결제 타임아웃·재전송이 겹치면 Saga 가 수십 초 걸린다. 그보다 길면 손으로 다시 확인하게 멈춘다
const MAX_MS = 120_000;

/** Saga 가 끝날 때까지 1초마다 다시 읽는다. 2분이 지나면 멈추고 "다시 확인" 버튼 */
function usePolling(active: boolean) {
  const [startedAt, setStartedAt] = useState(() => Date.now());
  const [stopped, setStopped] = useState(false);
  useEffect(() => {
    if (!active || stopped) {
      return;
    }
    const timer = setTimeout(() => setStopped(true), Math.max(0, startedAt + MAX_MS - Date.now()));
    return () => clearTimeout(timer);
  }, [active, stopped, startedAt]);
  return {
    interval: active && !stopped ? INTERVAL_MS : false,
    stopped: active && stopped,
    restart: () => {
      setStartedAt(Date.now());
      setStopped(false);
    },
  } as const;
}

function showCancelError(e: unknown) {
  showError(
    e instanceof ApiError ? e.message : "서버에 연결할 수 없습니다. 잠시 뒤 다시 시도해 주세요.",
    "취소하지 못했습니다",
  );
}

/**
 * 주문 취소 (ADR 0020). 진행 중이든 완료됐든 취소할 수 있고, 한 번 더 눌러 확인한다.
 * 결과는 바로 나지 않는다(진행 중이면 지금 단계 응답을 기다리고, 완료됐으면 환불·재고 반환을 거친다): 화면이 다시 갱신하며 보여 준다
 */
function CancelOrder({
  order,
  unpaid = false,
  onRequested,
}: {
  order: Order;
  /** 결제 대기 중: 기다릴 응답이 없어 바로 되돌린다 (ADR 0043). 결제 칸 바로 아래에 작은 글씨로 둔다 */
  unpaid?: boolean;
  onRequested: (updated: Order) => void;
}) {
  const [confirming, setConfirming] = useState(false);
  const [pending, setPending] = useState(false);
  if (!canCancel(order)) {
    return null;
  }

  async function submit() {
    setPending(true);
    try {
      onRequested(await cancelOrder(order.orderId));
    } catch (e) {
      showCancelError(e);
    } finally {
      setPending(false);
    }
  }

  // 완료된 주문은 남은 상품 전부를 취소·반품한다 (ADR 0024). 일부를 이미 돌려받았으면 남은 것만
  const partlyReturned = order.lines.some((l) => l.cancelled);
  // 쿠폰은 마지막 줄까지 취소할 때 돌려받는다 (ADR 0028)
  const couponNote = (order.couponDiscount ?? 0) > 0 ? " 쓴 쿠폰도 돌려받습니다." : "";
  const question = unpaid
    ? "결제 전인 주문을 취소할까요? 잡아 둔 재고·포인트를 바로 되돌립니다."
    : order.status !== "COMPLETED"
      ? "진행 중인 주문을 취소할까요? 지금 처리 중인 단계가 끝나면 되돌립니다."
      : partlyReturned
        ? `남은 상품의 결제 금액과 포인트를 환불하고 주문을 취소할까요?${couponNote}`
        : `결제 금액과 포인트를 환불하고 주문을 취소할까요?${couponNote}`;
  return (
    <div className={`flex flex-col gap-2 ${unpaid ? "" : "border-t pt-3"}`}>
      {confirming ? (
        <>
          <p className="text-sm">{question}</p>
          <div className="flex gap-2">
            <Button
              variant="destructive"
              size="sm"
              disabled={pending}
              onClick={() => void submit()}
            >
              {pending ? "요청 중..." : "취소하기"}
            </Button>
            <Button
              variant="ghost"
              size="sm"
              disabled={pending}
              onClick={() => setConfirming(false)}
            >
              아니요
            </Button>
          </div>
        </>
      ) : (
        <Button
          variant={unpaid ? "link" : "outline"}
          size="sm"
          className={`self-start ${unpaid ? "h-auto px-0 text-xs text-muted-foreground underline" : ""}`}
          onClick={() => setConfirming(true)}
        >
          {unpaid ? "결제하지 않고 취소" : "주문 취소"}
        </Button>
      )}
    </div>
  );
}

/**
 * 완료된 주문에서 상품을 골라 취소·반품 (ADR 0024). 줄 통째로, 완료 후 7일 안, 한 번에 하나씩.
 * 확인 단계에서 돌려받을 현금·포인트(현금 먼저)를 보여 준다. 실제 금액은 서버가 정해 취소 건에 남긴다
 */
function ReturnItems({
  order,
  names,
  onRequested,
}: {
  order: Order;
  names?: Readonly<Record<ProductId, string>>;
  onRequested: (updated: Order) => void;
}) {
  const [selected, setSelected] = useState<string[]>([]);
  const [confirming, setConfirming] = useState(false);
  const [pending, setPending] = useState(false);
  const lines = remainingLines(order);
  // 상품이 하나뿐이면 "주문 취소"와 같으므로 고르는 칸을 보이지 않는다
  if (!canReturnItems(order, new Date()) || lines.length < 2) {
    return null;
  }
  const preview = refundPreview(order, selected);

  function toggle(productId: string, checked: boolean) {
    setConfirming(false);
    setSelected((now) => (checked ? [...now, productId] : now.filter((id) => id !== productId)));
  }

  async function submit() {
    setPending(true);
    try {
      const result = await requestCancellation(order.orderId, selected);
      setSelected([]);
      setConfirming(false);
      onRequested(result.order);
    } catch (e) {
      showCancelError(e);
    } finally {
      setPending(false);
    }
  }

  return (
    <fieldset className="flex min-w-0 flex-col gap-2 border-t pt-3">
      <legend className="text-sm font-medium">상품 골라 취소·반품</legend>
      <ul className="flex flex-col gap-1 text-sm">
        {lines.map((l) => (
          <li key={l.productId}>
            <label className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={selected.includes(l.productId)}
                disabled={pending}
                onChange={(e) => toggle(l.productId, e.target.checked)}
              />
              <span className="min-w-0 break-words">
                {productName(l.productId, names)} × {l.quantity} · {won(refundableAmount(l))}
                {(l.discountShare ?? 0) > 0 && " (할인 몫 뺀 금액)"}
              </span>
            </label>
          </li>
        ))}
      </ul>
      {confirming ? (
        <>
          <p className="text-sm">
            선택한 상품을 취소·반품할까요? 현금 {won(preview.cash)}
            {preview.point > 0 ? `, 포인트 ${preview.point.toLocaleString("ko-KR")}P를` : "을"}{" "}
            돌려받습니다.
            {(order.couponDiscount ?? 0) > 0 &&
              selected.length < lines.length &&
              " 쿠폰 할인 몫을 뺀 금액이고, 쓴 쿠폰은 돌아오지 않습니다."}
          </p>
          <div className="flex gap-2">
            <Button
              variant="destructive"
              size="sm"
              disabled={pending}
              onClick={() => void submit()}
            >
              {pending ? "요청 중..." : "취소·반품하기"}
            </Button>
            <Button
              variant="ghost"
              size="sm"
              disabled={pending}
              onClick={() => setConfirming(false)}
            >
              아니요
            </Button>
          </div>
        </>
      ) : (
        <Button
          variant="outline"
          size="sm"
          className="self-start"
          disabled={selected.length === 0}
          onClick={() => setConfirming(true)}
        >
          선택 상품 취소·반품
        </Button>
      )}
    </fieldset>
  );
}

/** 취소·반품 내역 (취소 건마다 상품·돌려받는 금액·환불 상태) */
function Cancellations({
  cancellations,
  names,
}: {
  cancellations: OrderCancellation[];
  names?: Readonly<Record<ProductId, string>>;
}) {
  if (cancellations.length === 0) {
    return null;
  }
  return (
    <section className="flex flex-col gap-2 border-t pt-3" aria-label="취소·반품 내역">
      <h3 className="text-sm font-medium">취소·반품 내역</h3>
      <ul className="flex flex-col gap-2 text-sm">
        {cancellations.map((c) => {
          const view = cancellationView(c);
          return (
            <li key={c.cancellationId} className="flex flex-col gap-0.5 rounded-md border p-2">
              <span className="flex items-start justify-between gap-2">
                {c.productIds.map((id) => productName(id, names)).join(", ")}
                <ToneBadge label={view.label} tone={view.tone} />
              </span>
              <span className="text-muted-foreground">
                환불 {won(c.refundAmount)}
                {c.refundPoint > 0 && ` · 포인트 ${c.refundPoint.toLocaleString("ko-KR")}P`}
              </span>
              {view.note && <span className="text-xs text-muted-foreground">{view.note}</span>}
            </li>
          );
        })}
      </ul>
    </section>
  );
}

/** 주문 전체 환불의 상태 (ADR 0045). 상품별 취소·반품의 환불은 취소·반품 내역에 보인다 */
function WholeRefund({ refund }: { refund: OrderRefund }) {
  const view = refundView(refund.status);
  return (
    <section className="flex flex-col gap-0.5 border-t pt-3 text-sm" aria-label="환불">
      <span className="flex items-start justify-between gap-2">
        환불 {won(refund.amount)}
        <ToneBadge label={view.label} tone={view.tone} />
      </span>
      {view.note && <span className="text-xs text-muted-foreground">{view.note}</span>}
    </section>
  );
}

function OrderDetail({ orderId }: { orderId: string }) {
  const queryClient = useQueryClient();
  const [done, setDone] = useState(false);
  // 결제·취소를 냈으면 결과가 날 때까지 주문 화면 대신 안내를 보인다. 토스 결제창에서 돌아온 화면은 이 상태로 넘겨준다
  const location = useLocation();
  const [processing, setProcessing] = useState<Processing | null>(
    (location.state as { processing?: Processing } | null)?.processing ?? null,
  );
  const showProgress = useCallback(() => setProcessing(null), []);
  // 넘겨받은 상태는 한 번만 쓴다: 남겨 두면 나중에 새로고침할 때 끝난 결제를 또 확인 중이라고 보인다
  const navigate = useNavigate();
  useEffect(() => {
    if (location.state) {
      void navigate(location.pathname, { replace: true, state: null });
    }
  }, [location, navigate]);
  const polling = usePolling(!done);
  const order = useQuery({
    queryKey: ["order", orderId],
    queryFn: () => getOrder(orderId),
    refetchInterval: polling.interval,
  });
  const saga = useQuery({
    queryKey: ["order", orderId, "saga"],
    queryFn: () => getOrderSaga(orderId),
    refetchInterval: polling.interval,
  });
  const names = useQuery({
    queryKey: ["product-names", order.data?.lines.map((l) => l.productId)],
    queryFn: () => productNames(order.data?.lines.map((l) => l.productId) ?? []),
    enabled: order.isSuccess,
    staleTime: Infinity,
  });

  // 주문과 Saga 는 따로 읽어 같은 순간이 아닐 수 있다(그 사이 Saga 가 끝나면 주문은 아직 PENDING).
  // 둘 다 끝난 상태일 때만 갱신을 멈춘다. 렌더 중에 한 번만 바꾼다(끝난 뒤에는 다시 읽지 않아 값이 그대로다)
  // 완료된 주문에 취소를 요청했으면 취소가 끝날 때까지 계속 읽는다 (ADR 0020)
  // 상품별 취소·반품(ADR 0024)이 진행 중이어도 끝날 때까지 읽는다
  const cancelling =
    order.data !== undefined &&
    order.data.status !== "CANCELLED" &&
    (Boolean(order.data.cancelRequestedAt) || hasCancellationInProgress(order.data));
  // 되돌리기가 끝나도 PG 환불은 조금 뒤에 끝난다. 환불 결과까지 읽는다 (ADR 0045)
  const refunding =
    order.data !== undefined &&
    (isRefunding(order.data) ||
      awaitingRefundNews(order.data, saga.data?.history ?? [], order.dataUpdatedAt));
  const finished =
    saga.data !== undefined &&
    order.data !== undefined &&
    isFinished(saga.data.state) &&
    order.data.status !== "PENDING" &&
    !cancelling &&
    !refunding;
  if (finished && !done) {
    setDone(true);
  }
  if (finished && processing) {
    setProcessing(null);
  }
  // 캐시된 완료 주문으로 멈춘 뒤 다시 읽어 보니 (다른 탭 등에서) 취소·환불이 진행 중이면 갱신을 다시 시작한다
  if ((cancelling || refunding) && done) {
    setDone(false);
    polling.restart();
  }

  const error = order.error ?? saga.error;
  // 없는 주문과 남의 주문은 백엔드가 똑같이 404 로 답한다 (소유권 검사, ADR 0008)
  if (error instanceof ApiError && error.status === 404) {
    return <NotFoundPage embedded />;
  }
  if (error && !(order.data && saga.data)) {
    return (
      <LoadError
        error={error}
        retry={() => {
          void order.refetch();
          void saga.refetch();
        }}
      />
    );
  }
  if (processing && !finished) {
    return <ProcessingNotice kind={processing} onSkip={showProgress} />;
  }
  if (!order.data || !saga.data) {
    return <OrderDetailSkeleton />;
  }
  const steps = sagaSteps(saga.data, order.data);
  const needsPayment = awaitingPayment(saga.data, order.data);
  const refund = wholeRefund(order.data);

  // 취소가 접수되면 끝났던 주문도 다시 진행되므로 갱신을 다시 시작한다
  function onCancelRequested(updated: Order) {
    queryClient.setQueryData(["order", orderId], updated);
    setProcessing("cancel");
    refresh();
  }

  function onPaymentSettled(accepted: boolean) {
    if (accepted) {
      setProcessing("payment");
    }
    refresh();
  }

  // 결제를 냈거나 거절됐으면 바로 다시 읽고, 결제를 기다리다 갱신이 멈췄으면(2분) 다시 시작한다
  function refresh() {
    void queryClient.invalidateQueries({ queryKey: ["order", orderId] });
    void queryClient.invalidateQueries({ queryKey: ["orders"] });
    setDone(false);
    polling.restart();
  }

  return (
    <>
      <Card>
        <CardHeader className="flex flex-row items-start justify-between gap-4">
          <div className="flex flex-col gap-1">
            <CardTitle className="break-words">
              <h2>{orderTitle(order.data, names.data)}</h2>
            </CardTitle>
            <span className="font-mono text-xs text-muted-foreground">{order.data.orderId}</span>
          </div>
          <OrderStatusBadge
            status={order.data.status}
            cancelRequestedAt={order.data.cancelRequestedAt}
            awaitingPayment={needsPayment}
          />
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          <ul className="flex flex-col gap-1 text-sm">
            {order.data.lines.map((l) => (
              <li
                key={l.productId}
                className={`flex justify-between gap-4 ${l.cancelled ? "text-muted-foreground" : ""}`}
                data-cancelled={l.cancelled ? "true" : undefined}
              >
                <span className="min-w-0 break-words">
                  <span className={l.cancelled ? "line-through" : undefined}>
                    {productName(l.productId, names.data)} × {l.quantity}
                  </span>
                  {l.cancelled && <span className="ml-2 text-xs">취소·반품</span>}
                  {order.data.status === "COMPLETED" && !cancelling && !l.cancelled && (
                    <Link
                      to={reviewUrl(l.productId)}
                      className="ml-2 text-xs underline underline-offset-4"
                      aria-label={`${productName(l.productId, names.data)} 리뷰 쓰기`}
                    >
                      리뷰 쓰기
                    </Link>
                  )}
                </span>
                <span className="flex shrink-0 flex-col items-end whitespace-nowrap">
                  <span className={l.cancelled ? "line-through" : undefined}>
                    {won(l.unitPrice * l.quantity)}
                  </span>
                  {(l.discountShare ?? 0) > 0 && (
                    <span
                      className="text-xs text-muted-foreground"
                      data-testid={`discount-share-${l.productId}`}
                    >
                      쿠폰 할인 몫 -{won(l.discountShare ?? 0)}
                    </span>
                  )}
                </span>
              </li>
            ))}
          </ul>
          <dl className="grid grid-cols-2 gap-1 border-t pt-3 text-sm">
            <dt className="text-muted-foreground">주문 금액</dt>
            <dd className="text-right">{won(order.data.totalAmount)}</dd>
            {(order.data.couponDiscount ?? 0) > 0 && (
              <>
                <dt className="text-muted-foreground">쿠폰 할인</dt>
                <dd className="text-right" data-testid="coupon-discount">
                  -{won(order.data.couponDiscount ?? 0)}
                </dd>
              </>
            )}
            {order.data.pointAmount > 0 && (
              <>
                <dt className="text-muted-foreground">포인트</dt>
                <dd className="text-right">-{order.data.pointAmount.toLocaleString("ko-KR")}P</dd>
              </>
            )}
            <dt className="font-medium">결제 금액</dt>
            <dd className="text-right font-medium">{won(order.data.paidAmount)}</dd>
            <dt className="text-muted-foreground">주문 시각</dt>
            <dd className="text-right">{formatTime(order.data.createdAt)}</dd>
            {order.data.status === "COMPLETED" && order.data.returnableUntil && (
              <>
                <dt className="text-muted-foreground">취소·반품 기한</dt>
                <dd className="text-right" data-testid="returnable-until">
                  {isReturnWindowOver(order.data, new Date())
                    ? "지남"
                    : `${formatTime(order.data.returnableUntil)}까지`}
                </dd>
              </>
            )}
          </dl>
          {needsPayment && (
            <>
              <CheckoutPanel
                orderId={order.data.orderId}
                orderName={orderTitle(order.data, names.data)}
                amount={order.data.paidAmount}
                onSettled={onPaymentSettled}
              />
              <div className="flex flex-col gap-1">
                <p className="text-xs text-muted-foreground">
                  {saga.data.paymentDueAt
                    ? `${formatHourMinute(saga.data.paymentDueAt)}까지 결제해 주세요. 지나면 주문이 자동으로 취소됩니다.`
                    : "결제하지 않고 시간이 지나면 주문이 자동으로 취소됩니다."}
                </p>
                <CancelOrder order={order.data} unpaid onRequested={onCancelRequested} />
              </div>
            </>
          )}
          {order.data.cancelReason && (
            <p role="alert" className="text-sm text-destructive">
              취소 사유: {cancelReasonText(order.data.cancelReason, saga.data)}
            </p>
          )}
          {order.data.cancelRequestedAt && order.data.status !== "CANCELLED" && (
            <p role="status" className="text-sm text-muted-foreground">
              취소를 요청했습니다. 되돌리는 대로 아래에 진행 상황이 보입니다.
            </p>
          )}
          {hasCancellationInProgress(order.data) && order.data.status !== "CANCELLED" && (
            <p role="status" className="text-sm text-muted-foreground">
              선택한 상품을 취소·반품하는 중입니다. 환불·재고 반환이 끝나면 아래 내역에 완료로
              바뀝니다.
            </p>
          )}
          {refund && <WholeRefund refund={refund} />}
          <Cancellations cancellations={order.data.cancellations ?? []} names={names.data} />
          <ReturnItems order={order.data} names={names.data} onRequested={onCancelRequested} />
          {!needsPayment && <CancelOrder order={order.data} onRequested={onCancelRequested} />}
        </CardContent>
      </Card>

      <Card>
        <CardHeader className="flex flex-row items-center justify-between gap-4">
          <CardTitle>
            주문 처리 단계 · <span data-testid="saga-state">{sagaStateLabel(saga.data.state)}</span>
          </CardTitle>
          {!done &&
            (polling.stopped ? (
              <Button variant="outline" size="sm" onClick={polling.restart}>
                다시 확인
              </Button>
            ) : (
              <p role="status" className="text-sm text-muted-foreground">
                {needsPayment
                  ? "결제를 기다리는 중... 자동으로 갱신합니다"
                  : refunding && !cancelling
                    ? "환불 결과를 기다리는 중... 자동으로 갱신합니다"
                    : "진행 중... 자동으로 갱신합니다"}
              </p>
            ))}
        </CardHeader>
        <CardContent className="flex flex-col gap-6">
          <SagaStepList steps={steps} />
          {failureMessage(saga.data) && (
            <p className="text-sm">
              {failureMessage(saga.data)}
              {saga.data.compensating && " · 앞서 진행한 단계를 되돌리는 중입니다"}
            </p>
          )}
          <SagaTimeline saga={saga.data} />
        </CardContent>
      </Card>
    </>
  );
}

export function OrderDetailPage() {
  const { orderId = "" } = useParams();
  return (
    <Page title="주문 상세">
      <nav className="flex gap-2">
        <Button variant="ghost" size="sm" asChild>
          <Link to="/orders">← 주문 내역</Link>
        </Button>
      </nav>
      {UUID.test(orderId) ? (
        <OrderDetail key={orderId} orderId={orderId} />
      ) : (
        <NotFoundPage embedded />
      )}
    </Page>
  );
}
