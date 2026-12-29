import { useSignedIn } from "@commerce/bff/session";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { claimableCoupons } from "@/api/coupons";
import { usePosts } from "@/api/posts";
import { ClaimButton } from "@/components/claim-button";
import { claimState, couponTerms } from "@/lib/coupons";
import { won } from "@/lib/products";

/** 회원: 여기서 쿠폰을 받는다. 받은 쿠폰도 "받음"으로 남겨 받은 것을 알 수 있게 하고, 다 나간 것만 뺀다. 최소 주문 금액은 다른 상품과 함께 채울 수 있어 거르지 않고 보인다 */
function MemberCoupons() {
  const coupons = useQuery({ queryKey: ["coupons", "claimable"], queryFn: claimableCoupons });
  const shown = (coupons.data ?? []).filter((c) => claimState(c) !== "soldOut");
  if (shown.length === 0) {
    return null;
  }
  return (
    <ul aria-label="쿠폰" className="flex flex-col divide-y rounded-md border">
      {shown.map((c) => (
        <li key={c.id} className="flex items-center gap-3 px-3 py-2">
          <div className="flex min-w-0 flex-1 flex-col text-sm">
            <span className="font-medium break-words">{c.name}</span>
            <span className="text-xs text-muted-foreground">{couponTerms(c)}</span>
          </div>
          <ClaimButton coupon={c} />
        </li>
      ))}
    </ul>
  );
}

/** 로그인 전: 쿠폰은 회원만 받으므로 이벤트로 보낸다 */
function GuestCoupons() {
  const posts = usePosts();
  const discounts = (posts.data ?? []).flatMap((post) =>
    post.placement === "EVENT" && post.coupon && post.coupon.remainingQuantity > 0
      ? [post.coupon.discountAmount]
      : [],
  );
  if (discounts.length === 0) {
    return null;
  }
  return (
    <Link to="/events" className="self-start text-sm font-medium text-primary hover:underline">
      최대 {won(Math.max(...discounts))} 할인 쿠폰 받기 →
    </Link>
  );
}

/** 상품 상세의 쿠폰. 곁들이는 정보라 못 읽으면 보이지 않는다 */
export function ProductCoupons() {
  return useSignedIn() ? <MemberCoupons /> : <GuestCoupons />;
}
