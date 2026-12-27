import { startLogin } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { Button } from "@commerce/ui/button";
import { LoadError, Page } from "@commerce/ui/page";
import { ListSkeleton, ValueSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { claimableCoupons } from "@/api/coupons";
import { type EventCoupon, type EventPost, usePosts } from "@/api/posts";
import { ClaimButton } from "@/components/claim-button";

/** 이만큼 남으면 남은 수량을 보인다. 사실상 모두에게 주는 쿠폰의 큰 숫자는 뜻이 없다 */
const SHOW_REMAINING_UP_TO = 1_000;

function Remaining({ quantity }: { quantity: number }) {
  return quantity > SHOW_REMAINING_UP_TO ? null : (
    <span className="rounded-full bg-amber-100 px-2 py-0.5 text-xs font-medium text-amber-900 dark:bg-amber-950 dark:text-amber-200">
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

/** 마지막 날. 끝 시각에는 이미 끝났으므로 0시에 끝나면 그 전날이다 */
function lastDay(endsAt: string): string {
  return new Date(Date.parse(endsAt) - 1).toLocaleDateString("ko-KR", {
    timeZone: "Asia/Seoul",
    dateStyle: "long",
  });
}

/** 쿠폰이 있으면 왼쪽(좁은 화면은 위)에 할인액을 크게 보이는 쿠폰 모양 */
function EventCard({ event }: { event: EventPost }) {
  const { coupon } = event;
  return (
    <li className="flex flex-col overflow-hidden rounded-xl border bg-card text-card-foreground shadow-sm sm:flex-row">
      {coupon && (
        <div className="flex flex-col justify-center gap-1 border-b border-dashed bg-primary/10 px-6 py-5 sm:w-52 sm:shrink-0 sm:border-r sm:border-b-0 sm:text-center">
          <p className="text-2xl font-bold text-primary">
            {coupon.discountAmount.toLocaleString("ko-KR")}원 할인
          </p>
          {coupon.minOrderAmount > 0 && (
            <p className="text-xs">{coupon.minOrderAmount.toLocaleString("ko-KR")}원 이상 주문</p>
          )}
        </div>
      )}
      <div className="flex min-w-0 flex-1 flex-col gap-2 px-6 py-5">
        <h2 className="text-lg font-semibold break-words">{event.title}</h2>
        {event.description && (
          <p className="text-sm break-words whitespace-pre-line">{event.description}</p>
        )}
        <p className="text-xs text-muted-foreground">{lastDay(event.endsAt)}까지</p>
        {coupon && (
          <div className="mt-2">
            <CouponAction coupon={coupon} />
          </div>
        )}
      </div>
    </li>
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
  return (
    <ul aria-label="이벤트" className="flex flex-col gap-4">
      {events.map((event) => (
        <EventCard key={event.id} event={event} />
      ))}
    </ul>
  );
}

/** 이벤트 (ADR 0058·0059): 로그인하지 않아도 보고, 쿠폰은 회원이 받는다 */
export function EventsPage() {
  const signedIn = useSignedIn();
  return (
    <Page title="이벤트">
      <div className="flex flex-col gap-1">
        <h1 className="text-2xl font-bold">이벤트</h1>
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
