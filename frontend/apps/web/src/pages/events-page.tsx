import { startLogin } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { Button } from "@commerce/ui/button";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton, ValueSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { claimableCoupons } from "@/api/coupons";
import { type EventCoupon, usePosts } from "@/api/posts";
import { ClaimButton } from "@/components/claim-button";
import { couponTerms } from "@/lib/coupons";
import { formatTime } from "@/lib/orders/format";

/** 이만큼 남으면 남은 수량을 보인다. 사실상 모두에게 주는 쿠폰의 큰 숫자는 뜻이 없다 */
const SHOW_REMAINING_UP_TO = 1_000;

function Remaining({ quantity }: { quantity: number }) {
  return quantity > SHOW_REMAINING_UP_TO ? null : (
    <span className="text-sm text-muted-foreground">
      남은 수량 {quantity.toLocaleString("ko-KR")}장
    </span>
  );
}

/** 회원의 쿠폰 받기. 이미 받았는지는 쿠폰함과 같은 목록에서 읽는다 */
function ClaimEventCoupon({ couponId }: { couponId: string }) {
  const coupons = useQuery({ queryKey: ["coupons", "claimable"], queryFn: claimableCoupons });
  if (coupons.isPending) {
    return <ValueSkeleton />;
  }
  if (coupons.isError) {
    return <LoadError error={coupons.error} retry={() => coupons.refetch()} />;
  }
  const coupon = coupons.data.find((c) => c.id === couponId);
  if (!coupon) {
    return <p className="text-sm text-muted-foreground">지금은 받을 수 없는 쿠폰입니다.</p>;
  }
  return (
    <div className="flex items-center gap-3">
      <ClaimButton coupon={coupon} />
      <Remaining quantity={coupon.remainingQuantity} />
    </div>
  );
}

function CouponAction({ coupon }: { coupon: EventCoupon }) {
  const signedIn = useSignedIn();
  if (!signedIn) {
    // 로그인이 끝나면 이 화면으로 돌아온다
    return (
      <div className="flex items-center gap-3">
        <Button type="button" size="sm" onClick={() => void startLogin(true)}>
          {coupon.signup ? "가입하고 혜택 받기" : "로그인하고 쿠폰 받기"}
        </Button>
        {!coupon.signup && <Remaining quantity={coupon.remainingQuantity} />}
      </div>
    );
  }
  return coupon.signup ? (
    <p className="text-sm text-muted-foreground">새로 가입한 회원에게만 드립니다.</p>
  ) : (
    <ClaimEventCoupon couponId={coupon.id} />
  );
}

function EventList() {
  const posts = usePosts();
  if (posts.isPending) {
    return <ListSkeleton rows={3} />;
  }
  if (posts.isError) {
    return <LoadError error={posts.error} retry={() => posts.refetch()} />;
  }
  const events = posts.data.filter((post) => post.placement === "EVENT");
  if (events.length === 0) {
    return <p className="text-sm text-muted-foreground">지금 진행 중인 이벤트가 없습니다.</p>;
  }
  return events.map((event) => (
    <Section key={event.id} title={event.title}>
      {event.coupon && <p className="text-lg font-semibold">{couponTerms(event.coupon)}</p>}
      {event.description && (
        <p className="text-sm break-words whitespace-pre-line">{event.description}</p>
      )}
      <p className="text-sm text-muted-foreground">{formatTime(event.endsAt)}까지</p>
      {event.coupon && <CouponAction coupon={event.coupon} />}
    </Section>
  ));
}

/** 이벤트 (ADR 0058·0059): 로그인하지 않아도 보고, 쿠폰은 회원이 받는다 */
export function EventsPage() {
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
      <EventList />
    </Page>
  );
}
