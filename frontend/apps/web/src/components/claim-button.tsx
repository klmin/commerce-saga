import { ApiError } from "@commerce/bff/api";
import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { showToast } from "@commerce/ui/toast";
import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";

import { claimCoupon, type ClaimableCoupon, type MyCoupon } from "@/api/coupons";
import { claimState, lastDay } from "@/lib/coupons";

function announce({ name, expiresAt }: MyCoupon) {
  showToast(
    `${name}을 받았습니다. ${lastDay(expiresAt)}까지 쓸 수 있습니다.`,
    <Link to="/coupons">쿠폰함 보기</Link>,
  );
}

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

/**
 * 받기 버튼 하나. 여러 번 눌러도 한 장만 받는다(서버가 이미 받은 쿠폰을 돌려준다).
 * onClaimed 를 주면 받은 쿠폰으로 할 일과 알림을 부른 쪽이 정한다
 */
export function ClaimButton({
  coupon,
  label = "받기",
  onClaimed = announce,
}: {
  coupon: ClaimableCoupon;
  label?: string;
  onClaimed?: (claimed: MyCoupon) => void;
}) {
  const queryClient = useQueryClient();
  const [pending, setPending] = useState(false);
  const state = claimState(coupon);

  async function claim() {
    setPending(true);
    try {
      onClaimed(await claimCoupon(coupon.id));
    } catch (e) {
      showError(claimError(e), "쿠폰을 받지 못했습니다");
    } finally {
      setPending(false);
      // 받았든 다 나갔든 남은 수량·내 쿠폰을 다시 읽는다
      await queryClient.invalidateQueries({ queryKey: ["coupons"] });
    }
  }

  return (
    <div className="flex flex-col items-end gap-1">
      <Button
        type="button"
        size="sm"
        variant={state === "claimable" ? "default" : "outline"}
        disabled={state !== "claimable" || pending}
        onClick={() => void claim()}
        aria-label={`${coupon.name} ${label}`}
      >
        {state === "claimed"
          ? "받음"
          : state === "soldOut"
            ? "모두 나감"
            : pending
              ? "받는 중..."
              : label}
      </Button>
    </div>
  );
}
