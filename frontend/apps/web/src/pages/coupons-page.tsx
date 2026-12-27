import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { claimableCoupons, myCoupons } from "@/api/coupons";
import { ClaimButton } from "@/components/claim-button";
import { ToneBadge } from "@/components/tone-badge";
import { couponTerms, lastDay, MY_COUPON_STATE_LABEL, myCouponState } from "@/lib/coupons";
import { formatTime } from "@/lib/orders/format";

const MY_STATE_TONE = { usable: "success", used: "muted", expired: "muted" } as const;

/** 쿠폰함: 지금 받을 수 있는 쿠폰(선착순)과 내가 받은 쿠폰 (ADR 0028) */
export function CouponsPage() {
  const claimable = useQuery({ queryKey: ["coupons", "claimable"], queryFn: claimableCoupons });
  const mine = useQuery({ queryKey: ["coupons", "mine"], queryFn: myCoupons });
  const now = new Date();

  return (
    <Page title="쿠폰">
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
                    {formatTime(c.issueEndsAt)}까지 받기 · {lastDay(c.expiresAt)}까지 사용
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
          주문할 때 한 장을 고를 수 있습니다. 주문이 실패하거나 전부 취소되면 돌려받고, 일부만
          취소하면 돌려받지 않습니다.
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
                      {couponTerms(c)} · {lastDay(c.expiresAt)}까지 사용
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
