import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { showToast } from "@commerce/ui/toast";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { type FormEvent, useId, useState } from "react";
import { useNavigate } from "react-router";

import { claimableCoupons, type MyCoupon, myCoupons } from "@/api/coupons";
import { placeOrder } from "@/api/orders";
import { ClaimButton } from "@/components/claim-button";
import { ProductImage } from "@/components/product-image";
import { QuantityStepper } from "@/components/quantity-stepper";
import {
  applicableCoupons,
  claimableForOrder,
  couponRejectionMessage,
  couponTerms,
} from "@/lib/coupons";
import { ApiError } from "@commerce/bff/api";
import { MAX_QUANTITY, orderTotal, toOrderInput } from "@/lib/orders/order-input";
import { type Product, type ProductId, won } from "@/lib/products";
import { stockLabel, stockShortageMessage, stockState } from "@/lib/stock";
import { uuid } from "@commerce/bff/uuid";

type Props = {
  /** 주문할 상품 (고른 것만, 판매 중). 가격은 화면을 연 시점 값 */
  products: Product[];
  /** 상품 id → 지금 주문 가능한 재고 (모르면 없음) */
  stocks: Record<ProductId, number | undefined>;
  /** 내 포인트 잔액 (계정이 아직 없으면 null) */
  pointBalance: number | null | undefined;
  /** 고르고 온 수량 */
  initialQuantities: Record<ProductId, number>;
  /** 장바구니 주문이면 주문한 상품이 장바구니에서 빠진다 */
  fromCart?: boolean;
};

function toNumber(text: string): number {
  return /^\d+$/.test(text) ? Number(text) : 0;
}

function pricesOf(error: ApiError): Record<ProductId, number> {
  const prices = error.problem?.currentPrices;
  if (!Array.isArray(prices)) {
    return {};
  }
  return Object.fromEntries(prices.map((p) => [p.productId, p.price]));
}

/**
 * 주문 폼. 폼을 열 때 정한 Idempotency-Key 로 보낸다: 두 번 누르거나 응답을 못 받고 다시 눌러도 주문은 한 건 (시나리오 10).
 * 보이는 가격을 함께 보내고, 서버 가격과 다르면(409) 바뀐 가격을 보여 준 뒤 다시 누르면 그 가격으로 주문한다 (ADR 0016).
 * 성공하면 주문 상세(Saga 진행)로 간다
 */
export function OrderForm({
  products,
  stocks,
  pointBalance,
  initialQuantities,
  fromCart = false,
}: Props) {
  const id = useId();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [idempotencyKey, setIdempotencyKey] = useState(uuid);
  const [currentPrices, setCurrentPrices] = useState<Record<ProductId, number>>({});
  const [error, setError] = useState<string>();
  const [pending, setPending] = useState(false);
  const [entered, setQuantities] = useState(initialQuantities);
  // 품절 상품은 0 으로 두고 입력을 막는다 (ADR 0025). 그릴 때마다 지금 재고로 걸러 합계·주문 요청에서 뺀다.
  // 재고를 모르면(확인 불가) 막지 않는다: 서버가 다시 확인한다
  const quantities: Record<ProductId, number> = Object.fromEntries(
    products.map((p) => [p.id, stocks[p.id] === 0 ? 0 : (entered[p.id] ?? 1)]),
  );
  const [point, setPoint] = useState("");
  // 받은 쿠폰 (ADR 0028). 못 읽으면 쿠폰 없이 주문할 수 있다
  const coupons = useQuery({ queryKey: ["coupons", "mine"], queryFn: myCoupons });
  const [couponId, setCouponId] = useState("");
  // 아직 받지 않은 쿠폰도 여기서 받아 바로 쓴다. 못 읽으면 보이지 않을 뿐이다
  const claimable = useQuery({ queryKey: ["coupons", "claimable"], queryFn: claimableCoupons });

  // 409 로 받은 지금 가격이 있으면 그 가격으로 보여 주고 보낸다
  const shown = products.map((p) => ({
    ...p,
    price: currentPrices[p.id] ?? p.price,
    previousPrice:
      currentPrices[p.id] !== undefined && currentPrices[p.id] !== p.price ? p.price : undefined,
  }));
  const total = orderTotal(quantities, shown);
  // 수량을 바꿔 조건(최소 주문 금액 등)에 맞지 않게 되면 고른 쿠폰은 빠진다
  const applicable = applicableCoupons(coupons.data ?? [], total, new Date());
  const coupon = applicable.find((c) => c.id === couponId);
  const discount = coupon?.discountAmount ?? 0;
  // 한 건에 한 장이라 지금 고른 것보다 많이 깎는 쿠폰만 권한다
  const toClaim = claimableForOrder(claimable.data ?? [], total, new Date()).filter(
    (c) => c.discountAmount > discount,
  );
  const pointAmount = toNumber(point);
  // 막지는 않는다: 결과는 서버(Saga 포인트 단계)가 정하고, 모자라면 되돌린다
  const overBalance = pointBalance != null && pointAmount > pointBalance;
  const toPay = Math.max(0, total - discount - pointAmount);

  // 다시 읽기(ClaimButton)가 늦거나 실패해도 쿠폰 없이 주문되지 않게, 받은 쿠폰을 내 쿠폰에 바로 더한다
  function applyClaimed(claimed: MyCoupon) {
    queryClient.setQueryData<MyCoupon[]>(["coupons", "mine"], (mine = []) => [
      ...mine.filter((c) => c.id !== claimed.id),
      claimed,
    ]);
    setCouponId(claimed.id);
    showToast(`${claimed.name}을 받아 이 주문에 적용했습니다.`);
  }

  const showOrderError = (message: string) => showError(message, "주문하지 못했습니다");

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) {
      return;
    }
    const parsed = toOrderInput({ quantities, pointAmount: point }, shown, coupon);
    if ("error" in parsed) {
      setError(parsed.error);
      return;
    }
    setPending(true);
    setError(undefined);
    try {
      const order = await placeOrder(
        fromCart ? { ...parsed.input, fromCart } : parsed.input,
        idempotencyKey,
      );
      // 먼저 옮긴다: 장바구니를 다시 읽으면 주문한 상품이 빠져 이 폼이 "주문할 상품이 없습니다"로 바뀐다
      void navigate(`/orders/${order.orderId}`);
      void queryClient.invalidateQueries();
    } catch (e) {
      if (e instanceof ApiError && e.status === 409 && e.problem?.insufficientStock?.length) {
        // 주문 전 재고 확인에서 모자람 (ADR 0025). 주문은 만들어지지 않았고 키도 남지 않아 수량을 고쳐 다시 보내면 된다
        showOrderError(stockShortageMessage(e.problem.insufficientStock, shown));
      } else if (e instanceof ApiError && e.status === 409 && e.problem?.couponRejection) {
        // 주문 전 쿠폰 확인에서 쓸 수 없음 (ADR 0030). 주문·키가 남지 않았다. 고른 쿠폰을 빼고 내 쿠폰을 다시 읽어
        // 쓸 수 있는 것만 다시 보여 준다
        setCouponId("");
        void queryClient.invalidateQueries({ queryKey: ["coupons", "mine"] });
        showOrderError(couponRejectionMessage(e.problem.couponRejection));
      } else if (e instanceof ApiError && e.status === 409) {
        // 화면 가격과 지금 가격이 다르다. 주문은 만들어지지 않았고 키도 남지 않아 같은 키로 다시 보내면 된다
        setCurrentPrices((prev) => ({ ...prev, ...pricesOf(e) }));
        showOrderError(
          "그사이 상품 가격이 바뀌었습니다. 바뀐 가격을 확인한 뒤 다시 주문하기를 눌러 주세요.",
        );
      } else if (
        e instanceof ApiError &&
        e.status === 422 &&
        e.message.includes("주문할 수 없는 상품")
      ) {
        // 판매 중지·없는 상품. 주문은 만들어지지 않았다
        showOrderError(e.message);
      } else if (e instanceof ApiError && e.status === 422) {
        // 이 키로 이미 다른 내용의 주문이 있다 (앞 요청이 실제로는 접수됐을 수 있다). 새 키로 다시 받는다
        setIdempotencyKey(uuid());
        showOrderError(
          "앞서 보낸 주문과 내용이 달라 접수하지 않았습니다. 주문 내역을 확인한 뒤 다시 주문해 주세요.",
        );
      } else if (e instanceof ApiError) {
        showOrderError(e.message);
      } else {
        // 응답을 못 받았다(시간 초과 등). 같은 키로 다시 보내야 주문이 두 번 생기지 않는다
        console.error("place order failed", e);
        showOrderError(
          "주문 결과를 받지 못했습니다. 다시 누르면 같은 주문으로 처리되어 두 번 주문되지 않습니다.",
        );
      }
    } finally {
      setPending(false);
    }
  }

  const errorId = `${id}-error`;
  return (
    <form onSubmit={onSubmit} className="flex flex-col gap-6" aria-describedby={errorId} noValidate>
      <ul className="flex flex-col divide-y rounded-md border" aria-label="주문 상품">
        {shown.map((p) => {
          const stock = stocks[p.id];
          const soldOut = stock === 0;
          return (
            <li key={p.id} className="flex flex-wrap items-center gap-4 p-3">
              <ProductImage product={p} decorative className="w-16 shrink-0" />
              <div className="flex min-w-32 flex-1 flex-col">
                <span className="text-sm font-medium">{p.name}</span>
                <span className="text-sm text-muted-foreground">
                  {p.previousPrice !== undefined && (
                    <>
                      <s>{won(p.previousPrice)}</s>{" "}
                      <span className="font-medium text-destructive">→ </span>
                    </>
                  )}
                  <span data-testid={`price-${p.id}`}>{won(p.price)}</span> ·{" "}
                  {stockLabel(stockState(stock))}
                </span>
                {!soldOut && stock !== undefined && quantities[p.id] > stock && (
                  <span className="text-sm text-destructive">{stock}개까지 주문할 수 있습니다</span>
                )}
              </div>
              <QuantityStepper
                name={p.name}
                value={quantities[p.id]}
                max={Math.min(stock || MAX_QUANTITY, MAX_QUANTITY)}
                disabled={soldOut || pending}
                onChange={(quantity) => setQuantities((q) => ({ ...q, [p.id]: quantity }))}
              />
            </li>
          );
        })}
      </ul>

      <div className="flex flex-col gap-2">
        <Label htmlFor={`${id}-coupon`}>쿠폰</Label>
        <select
          id={`${id}-coupon`}
          className="h-9 rounded-md border border-input bg-transparent px-2 text-sm"
          value={coupon?.id ?? ""}
          onChange={(e) => setCouponId(e.target.value)}
          disabled={applicable.length === 0}
        >
          <option value="">쿠폰 쓰지 않음</option>
          {applicable.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name} ({couponTerms(c)})
            </option>
          ))}
        </select>
        <p className="text-xs text-muted-foreground">
          {coupons.isLoadingError
            ? "쿠폰을 불러오지 못했습니다. 쿠폰 없이 주문할 수 있습니다."
            : coupons.isPending
              ? "쿠폰을 불러오는 중..."
              : applicable.length === 0
                ? toClaim.length > 0
                  ? "아래 쿠폰을 받으면 이 주문에 바로 쓸 수 있습니다."
                  : "이 주문에 쓸 수 있는 쿠폰이 없습니다."
                : "쿠폰은 주문 한 건에 한 장. 주문을 전부 취소하면 돌려받고, 일부만 취소하면 돌려받지 않습니다."}
        </p>
        {toClaim.length > 0 && (
          <ul
            aria-label="받아서 쓸 수 있는 쿠폰"
            className="flex flex-col divide-y rounded-md border"
          >
            {toClaim.map((c) => (
              <li key={c.id} className="flex items-center gap-3 px-3 py-2">
                <div className="flex min-w-0 flex-1 flex-col text-sm">
                  <span className="font-medium break-words">{c.name}</span>
                  <span className="text-xs text-muted-foreground">{couponTerms(c)}</span>
                </div>
                <ClaimButton coupon={c} label="받아서 쓰기" onClaimed={applyClaimed} />
              </li>
            ))}
          </ul>
        )}
      </div>

      <div className="flex flex-col gap-2">
        <Label htmlFor={`${id}-point`}>사용할 포인트</Label>
        <Input
          id={`${id}-point`}
          inputMode="numeric"
          pattern="\d*"
          placeholder="0"
          maxLength={9}
          value={point}
          onChange={(e) => setPoint(e.target.value)}
        />
        <p
          className={`text-xs ${overBalance ? "text-destructive" : "text-muted-foreground"}`}
          aria-live="polite"
        >
          {pointBalance == null
            ? "포인트 계정을 만드는 중입니다. 지금 포인트를 쓰면 주문이 취소될 수 있습니다."
            : `보유 ${pointBalance.toLocaleString("ko-KR")}P. ${overBalance ? "보유 포인트보다 많아 이대로 주문하면 자동으로 취소됩니다." : "보유 포인트까지 쓸 수 있습니다."}`}
        </p>
      </div>

      <dl className="grid grid-cols-2 gap-1 text-sm">
        <dt className="text-muted-foreground">주문 금액</dt>
        <dd className="text-right">{won(total)}</dd>
        {coupon && (
          <>
            <dt className="text-muted-foreground">쿠폰 할인</dt>
            <dd className="text-right" data-testid="coupon-discount">
              -{won(discount)}
            </dd>
          </>
        )}
        {pointAmount > 0 && (
          <>
            <dt className="text-muted-foreground">포인트</dt>
            <dd className="text-right">-{pointAmount.toLocaleString("ko-KR")}P</dd>
          </>
        )}
        <dt className="font-medium">결제할 금액</dt>
        <dd className="text-right font-medium">{won(toPay)}</dd>
      </dl>

      <Button type="submit" disabled={pending}>
        {pending ? "주문하는 중..." : "주문하기"}
      </Button>
      <div id={errorId}>
        {error && (
          <p role="alert" className="text-sm text-destructive">
            {error}
          </p>
        )}
      </div>
    </form>
  );
}
