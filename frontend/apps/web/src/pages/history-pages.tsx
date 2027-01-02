import { Button } from "@commerce/ui/button";
import { useQuery } from "@tanstack/react-query";
import { cn } from "cn";
import type { ReactNode } from "react";
import { Link, useSearchParams } from "react-router";

import {
  myNotifications,
  myPayments,
  type Notification,
  NOTIFICATIONS_PAGE_SIZE,
  PAYMENTS_PAGE_SIZE,
} from "@/api/history";
import { myPointBalance, myPointHistory, POINT_HISTORY_PAGE_SIZE } from "@/api/points";
import { CursorNav } from "@/components/cursor-nav";
import { RestockSubscriptions } from "@/components/restock-subscriptions";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton, ValueSkeleton } from "@commerce/ui/skeletons";
import { ToneBadge } from "@/components/tone-badge";
import { UnreadDot } from "@/components/unread-dot";
import {
  NOTIFICATIONS,
  useNotificationProductNames,
  useReadNotifications,
} from "@/hooks/use-notifications";
import { uuidCursor } from "@/lib/history/cursor";
import {
  isUnread,
  notificationLink,
  notificationTypeLabel,
  paymentStatusLabel,
  pointEntryView,
  signedPoints,
} from "@/lib/history/labels";
import { formatTime } from "@/lib/orders/format";
import { productName, won } from "@/lib/products";

// 결제 사유 중 결제사가 준 것만 한국어다. 서버 내부 사유(refunded: …)는 상태 배지로 충분해 보이지 않는다
const HANGUL = /[가-힣]/;

/** 커서 목록 공통: 불러오는 중·오류·빈 목록 */
function CursorList<T>({
  query,
  before,
  empty,
  children,
}: {
  query: {
    isPending: boolean;
    isError: boolean;
    error: unknown;
    data?: T[];
    refetch: () => unknown;
  };
  before: unknown;
  empty: [first: string, more: string];
  children: (items: T[]) => ReactNode;
}) {
  if (query.isPending) {
    return <ListSkeleton />;
  }
  if (query.isError || !query.data) {
    return <LoadError error={query.error} retry={() => query.refetch()} />;
  }
  if (query.data.length === 0) {
    return (
      <p className="text-sm text-muted-foreground">{before !== undefined ? empty[1] : empty[0]}</p>
    );
  }
  return <div className="flex flex-col gap-4">{children(query.data)}</div>;
}

/** 가입 직후에는 포인트 계정이 아직 없을 수 있다: auth.events 로 몇 초 안에 생긴다 (시나리오 13) */
function PointBalance() {
  const balance = useQuery({ queryKey: ["points", "balance"], queryFn: myPointBalance });
  if (balance.isPending) {
    return <ValueSkeleton />;
  }
  if (balance.isError) {
    return <LoadError error={balance.error} retry={() => balance.refetch()} />;
  }
  if (balance.data === null) {
    return (
      <p className="text-sm text-muted-foreground">
        포인트 계정을 만드는 중입니다. 잠시 뒤 새로고침해 주세요.
      </p>
    );
  }
  return <p className="text-2xl font-semibold">{balance.data.toLocaleString("ko-KR")}P</p>;
}

export function PointsPage() {
  const [params] = useSearchParams();
  const before = uuidCursor(params.get("before") ?? undefined);
  const history = useQuery({
    queryKey: ["points", "history", before],
    queryFn: () => myPointHistory(before),
  });
  return (
    <Page title="포인트">
      <Section title="내 포인트">
        <PointBalance />
      </Section>
      <Section title="포인트 내역">
        <p className="text-sm text-muted-foreground">
          주문이 취소되면 쓴 포인트를 돌려받습니다(환불됨). 잔액이 모자라 쓰지 못한 주문은
          &quot;사용 안 됨&quot;으로 남습니다.
        </p>
        <CursorList
          query={history}
          before={before}
          empty={["아직 포인트 내역이 없습니다.", "더 이전 내역이 없습니다."]}
        >
          {(entries) => (
            <>
              <ul className="flex flex-col divide-y">
                {entries.map((e) => {
                  const view = pointEntryView(e);
                  const detail = (
                    <>
                      <div className="flex flex-1 flex-col">
                        <span className="font-medium">{view.title}</span>
                        <span className="text-sm text-muted-foreground">
                          {formatTime(e.createdAt)}
                          {view.delta === 0 && ` · ${view.amount.toLocaleString("ko-KR")}P`}
                        </span>
                      </div>
                      <span
                        className={cn(
                          "w-24 text-right font-medium tabular-nums",
                          view.delta > 0 && "text-emerald-700 dark:text-emerald-400",
                          view.delta === 0 && "text-muted-foreground",
                        )}
                      >
                        {signedPoints(view.delta)}
                      </span>
                      <ToneBadge {...view.status} />
                    </>
                  );
                  return (
                    <li key={e.entryId}>
                      {e.orderId ? (
                        <Link
                          to={`/orders/${e.orderId}`}
                          className="flex items-center gap-4 py-3 hover:bg-muted/50"
                        >
                          {detail}
                        </Link>
                      ) : (
                        <div className="flex items-center gap-4 py-3">{detail}</div>
                      )}
                    </li>
                  );
                })}
              </ul>
              <CursorNav
                basePath="/points"
                isFirstPage={!before}
                nextCursor={
                  entries.length === POINT_HISTORY_PAGE_SIZE ? entries.at(-1)?.entryId : undefined
                }
                moreLabel="이전 내역 더 보기"
              />
            </>
          )}
        </CursorList>
      </Section>
    </Page>
  );
}

export function PaymentsPage() {
  const [params] = useSearchParams();
  const before = uuidCursor(params.get("before") ?? undefined);
  const payments = useQuery({
    queryKey: ["payments", before],
    queryFn: () => myPayments(before),
  });
  return (
    <Page title="결제·환불 내역">
      <Section
        title="결제·환불 내역"
        action={
          <Button variant="ghost" size="sm" asChild>
            <Link to="/orders">← 주문 내역</Link>
          </Button>
        }
      >
        <p className="text-sm text-muted-foreground">
          결제 단계까지 간 주문만 남습니다. 승인 뒤 주문이 취소되면 결제사 환불까지 끝나
          &quot;환불됨&quot;이 되고, 결제사 응답이 늦은 결제는 결과가 확정될 때까지 &quot;결과 확인
          중&quot;입니다.
        </p>
        <CursorList
          query={payments}
          before={before}
          empty={["아직 결제가 없습니다.", "더 이전 결제가 없습니다."]}
        >
          {(items) => (
            <>
              <ul className="flex flex-col divide-y">
                {items.map((p) => (
                  <li key={p.paymentId}>
                    <Link
                      to={`/orders/${p.orderId}`}
                      className="flex items-center gap-4 py-3 hover:bg-muted/50"
                    >
                      <div className="flex flex-1 flex-col">
                        <span className="font-medium">{won(p.amount)}</span>
                        <span className="text-sm text-muted-foreground">
                          {formatTime(p.createdAt)}
                          {p.updatedAt !== p.createdAt && ` · 변경 ${formatTime(p.updatedAt)}`}
                          {p.reason && HANGUL.test(p.reason) && ` · ${p.reason}`}
                        </span>
                      </div>
                      <ToneBadge {...paymentStatusLabel(p.status)} />
                    </Link>
                  </li>
                ))}
              </ul>
              <CursorNav
                basePath="/payments"
                isFirstPage={!before}
                nextCursor={
                  items.length === PAYMENTS_PAGE_SIZE ? items.at(-1)?.paymentId : undefined
                }
                moreLabel="이전 결제 더 보기"
              />
            </>
          )}
        </CursorList>
      </Section>
    </Page>
  );
}

function NotificationItem({
  n,
  productTitle,
  onRead,
}: {
  n: Notification;
  productTitle?: string;
  onRead: () => void;
}) {
  const body = (
    <>
      <div className="flex flex-1 flex-col">
        {productTitle && <span className="font-medium">{productTitle}</span>}
        <span className={cn(isUnread(n) && "font-semibold")}>
          {isUnread(n) && <UnreadDot />}
          {n.message}
        </span>
        <span className="text-sm text-muted-foreground">{formatTime(n.createdAt)}</span>
      </div>
      <ToneBadge {...notificationTypeLabel(n.type)} />
    </>
  );
  const to = notificationLink(n);
  return to ? (
    <Link to={to} onClick={onRead} className="flex items-center gap-4 py-3 hover:bg-muted/50">
      {body}
    </Link>
  ) : (
    <div className="flex items-center gap-4 py-3">{body}</div>
  );
}

export function NotificationsPage() {
  const [params] = useSearchParams();
  const before = uuidCursor(params.get("before") ?? undefined);
  const notifications = useQuery({
    queryKey: [...NOTIFICATIONS, "page", before],
    queryFn: () => myNotifications(before),
  });
  const names = useNotificationProductNames(notifications.data);
  const { read } = useReadNotifications();
  return (
    <Page title="알림">
      <Section title="알림">
        <p className="text-sm text-muted-foreground">
          주문이 완료되거나 취소되면, 그리고 재입고 알림을 신청한 상품이 다시 들어오면 알림이
          남습니다. 몇 초 늦게 보일 수 있습니다.
        </p>
        <CursorList
          query={notifications}
          before={before}
          empty={["아직 알림이 없습니다.", "더 이전 알림이 없습니다."]}
        >
          {(items) => (
            <>
              <ul className="flex flex-col divide-y">
                {items.map((n) => (
                  <li key={n.id}>
                    <NotificationItem
                      n={n}
                      productTitle={n.productId ? productName(n.productId, names.data) : undefined}
                      onRead={() => read(n)}
                    />
                  </li>
                ))}
              </ul>
              <CursorNav
                basePath="/notifications"
                isFirstPage={!before}
                nextCursor={items.length === NOTIFICATIONS_PAGE_SIZE ? items.at(-1)?.id : undefined}
                moreLabel="이전 알림 더 보기"
              />
            </>
          )}
        </CursorList>
      </Section>
      <Section title="재입고 알림 신청">
        <RestockSubscriptions />
      </Section>
    </Page>
  );
}
