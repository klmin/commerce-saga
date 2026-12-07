import { Button } from "@commerce/ui/button";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";

import { claimableCoupons, claimCoupon, type ClaimableCoupon, myCoupons } from "@/api/coupons";
import { ToneBadge } from "@/components/tone-badge";
import { ApiError } from "@commerce/bff/api";
import { claimState, couponTerms, MY_COUPON_STATE_LABEL, myCouponState } from "@/lib/coupons";
import { formatTime } from "@/lib/orders/format";

const MY_STATE_TONE = { usable: "success", used: "muted", expired: "muted" } as const;

function claimError(e: unknown): string {
  if (e instanceof ApiError && e.status === 409) {
    return e.problem?.reason === "soldOut"
      ? "쿠폰이 모두 나갔습니다."
      : "지금은 받을 수 있는 기간이 아닙니다.";
  }
  if (e instanceof ApiError) {
    return e.message;
  }
  return "서버에 연결할 수 없습니다. 잠시 뒤 다시 시도해 주세요.";
}

/** 받기 버튼 하나. 여러 번 눌러도 한 장만 받는다(서버가 이미 받은 쿠폰을 돌려준다) */
function ClaimButton({ coupon }: { coupon: ClaimableCoupon }) {
  const queryClient = useQueryClient();
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string>();
  const state = claimState(coupon);

  async function claim() {
    setPending(true);
    setError(undefined);
    try {
      await claimCoupon(coupon.id);
    } catch (e) {
      setError(claimError(e));
    } finally {
      setPending(false);
      // 받았든 다 나갔든 남은 수량·내 쿠폰을 다시 읽는다
      await queryClient.invalidateQueries({ queryKey: ["coupons"] });
    }
  }

  return (
    <div className="flex flex-col items-end gap-1">
      <Button
        size="sm"
        variant={state === "claimable" ? "default" : "outline"}
        disabled={state !== "claimable" || pending}
        onClick={() => void claim()}
        aria-label={`${coupon.name} 받기`}
      >
        {state === "claimed"
          ? "받음"
          : state === "soldOut"
            ? "모두 나감"
            : pending
              ? "받는 중..."
              : "받기"}
      </Button>
      {error && (
        <p role="alert" className="text-xs text-destructive">
          {error}
        </p>
      )}
    </div>
  );
}

/** 쿠폰함: 지금 받을 수 있는 쿠폰(선착순)과 내가 받은 쿠폰 (ADR 0028) */
export function CouponsPage() {
  const claimable = useQuery({ queryKey: ["coupons", "claimable"], queryFn: claimableCoupons });
  const mine = useQuery({ queryKey: ["coupons", "mine"], queryFn: myCoupons });
  const now = new Date();

  return (
    <Page>
      <Section title="받을 수 있는 쿠폰">
        {claimable.isPending ? (
          <ListSkeleton />
        ) : claimable.isError ? (
          <LoadError error={claimable.error} retry={() => claimable.refetch()} />
        ) : claimable.data.length === 0 ? (
          <p className="text-sm text-muted-foreground">지금 받을 수 있는 쿠폰이 없습니다.</p>
        ) : (
          <ul className="flex flex-col divide-y" aria-label="받을 수 있는 쿠폰">
            {claimable.data.map((c) => (
              <li key={c.id} className="flex items-center gap-4 py-3">
                <div className="flex flex-1 flex-col">
                  <span className="font-medium">{c.name}</span>
                  <span className="text-sm text-muted-foreground">
                    {couponTerms(c)} · 남은 수량 {c.remainingQuantity.toLocaleString("ko-KR")}장 ·{" "}
                    {formatTime(c.issueEndsAt)}까지 받기
                  </span>
                </div>
                <ClaimButton coupon={c} />
              </li>
            ))}
          </ul>
        )}
      </Section>

      <Section title="내 쿠폰">
        <p className="text-sm text-muted-foreground">
          주문할 때 한 장을 고를 수 있습니다. 주문이 실패하거나 취소되면 쓴 쿠폰을 돌려받습니다.
        </p>
        {mine.isPending ? (
          <ListSkeleton />
        ) : mine.isError ? (
          <LoadError error={mine.error} retry={() => mine.refetch()} />
        ) : mine.data.length === 0 ? (
          <p className="text-sm text-muted-foreground">아직 받은 쿠폰이 없습니다.</p>
        ) : (
          <ul className="flex flex-col divide-y" aria-label="내 쿠폰">
            {mine.data.map((c) => {
              const state = myCouponState(c, now);
              return (
                <li key={c.id} className="flex items-center gap-4 py-3" data-state={state}>
                  <div className="flex flex-1 flex-col">
                    <span className="font-medium">{c.name}</span>
                    <span className="text-sm text-muted-foreground">
                      {couponTerms(c)} · {formatTime(c.expiresAt)}까지
                      {c.usedOrderId && (
                        <>
                          {" · "}
                          <Link to={`/orders/${c.usedOrderId}`} className="underline">
                            사용한 주문
                          </Link>
                        </>
                      )}
                    </span>
                  </div>
                  <ToneBadge label={MY_COUPON_STATE_LABEL[state]} tone={MY_STATE_TONE[state]} />
                </li>
              );
            })}
          </ul>
        )}
      </Section>
    </Page>
  );
}
