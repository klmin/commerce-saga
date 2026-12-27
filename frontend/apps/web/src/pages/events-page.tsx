import { startLogin } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { Button } from "@commerce/ui/button";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ValueSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { claimableCoupons } from "@/api/coupons";
import { ClaimButton } from "@/components/claim-button";
import { ToneBadge } from "@/components/tone-badge";
import { couponTerms } from "@/lib/coupons";
import { eventEnded, SHOP_EVENTS, type ShopEvent } from "@/lib/events";
import { formatTime } from "@/lib/orders/format";

/** 회원의 쿠폰 받기. 남은 수량과 이미 받았는지는 쿠폰함과 같은 목록에서 읽는다 */
function ClaimEventCoupon({ event }: { event: ShopEvent }) {
  const coupons = useQuery({ queryKey: ["coupons", "claimable"], queryFn: claimableCoupons });
  if (coupons.isPending) {
    return <ValueSkeleton />;
  }
  if (coupons.isError) {
    return <LoadError error={coupons.error} retry={() => coupons.refetch()} />;
  }
  const coupon = coupons.data.find((c) => c.id === event.coupon.id);
  if (!coupon) {
    return <p className="text-sm text-muted-foreground">지금은 받을 수 없는 쿠폰입니다.</p>;
  }
  return (
    <div className="flex items-center gap-3">
      <ClaimButton coupon={coupon} />
      {event.limited && (
        <span className="text-sm text-muted-foreground">
          남은 수량 {coupon.remainingQuantity.toLocaleString("ko-KR")}장
        </span>
      )}
    </div>
  );
}

function EventAction({ event }: { event: ShopEvent }) {
  const signedIn = useSignedIn();
  if (!signedIn) {
    // 끝나면 이 화면으로 돌아온다
    return (
      <Button type="button" size="sm" className="self-start" onClick={() => void startLogin(true)}>
        {event.method === "signup" ? "가입하고 혜택 받기" : "로그인하고 쿠폰 받기"}
      </Button>
    );
  }
  return event.method === "signup" ? (
    <p className="text-sm text-muted-foreground">새로 가입한 회원에게만 드립니다.</p>
  ) : (
    <ClaimEventCoupon event={event} />
  );
}

/** 이벤트 (ADR 0058): 로그인하지 않아도 보고, 쿠폰은 회원이 받는다 */
export function EventsPage() {
  const now = new Date();
  const signedIn = useSignedIn();
  return (
    <Page title="이벤트">
      <div className="flex flex-col gap-1">
        <h1 className="text-xl font-semibold">이벤트</h1>
        <p className="text-sm text-muted-foreground">
          포트폴리오용 예시 이벤트입니다. 받은 쿠폰은 이 사이트에서 주문할 때 쓸 수 있습니다.
          {signedIn && (
            <>
              {" "}
              <Link to="/coupons" className="underline">
                쿠폰함 보기
              </Link>
            </>
          )}
        </p>
      </div>
      {SHOP_EVENTS.map((event) => {
        const ended = eventEnded(event, now);
        return (
          <Section
            key={event.id}
            title={event.title}
            action={
              <ToneBadge label={ended ? "종료" : "진행 중"} tone={ended ? "muted" : "success"} />
            }
          >
            <p className="text-lg font-semibold">{couponTerms(event.coupon)}</p>
            <p className="text-sm">{event.description}</p>
            <p className="text-sm text-muted-foreground">{formatTime(event.endsAt)}까지</p>
            {!ended && <EventAction event={event} />}
          </Section>
        );
      })}
    </Page>
  );
}
