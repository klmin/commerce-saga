import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useId } from "react";

import { createCoupon, listCoupons } from "@/api/admin";
import {
  COUPON_PHASE_LABEL,
  couponPhase,
  MAX_DAYS,
  NAME_MAX_LENGTH,
  parseCreateCouponInput,
} from "@/lib/coupon-input";
import { formatTime, won } from "@/lib/format";

import { ActionForm, type SubmitResult } from "./product-forms";

function Field({
  name,
  label,
  hint,
  numeric = false,
  defaultValue,
  maxLength,
}: {
  name: string;
  label: string;
  hint?: string;
  numeric?: boolean;
  defaultValue?: string;
  maxLength?: number;
}) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1">
      <Label htmlFor={id}>{label}</Label>
      <Input
        id={id}
        name={name}
        inputMode={numeric ? "numeric" : undefined}
        className={numeric ? "w-48" : undefined}
        defaultValue={defaultValue}
        maxLength={maxLength}
      />
      {hint && <p className="text-xs text-muted-foreground">{hint}</p>}
    </div>
  );
}

function CouponList() {
  const coupons = useQuery({ queryKey: ["admin-coupons"], queryFn: listCoupons });
  if (coupons.isPending) {
    return <ListSkeleton rows={3} />;
  }
  if (coupons.isError) {
    return <LoadError error={coupons.error} retry={() => coupons.refetch()} />;
  }
  if (coupons.data.length === 0) {
    return <p className="text-sm text-muted-foreground">아직 만든 쿠폰이 없습니다.</p>;
  }
  const now = new Date();
  return (
    <ul aria-label="쿠폰 목록" className="flex flex-col divide-y text-sm">
      {coupons.data.map((c) => (
        <li key={c.id} className="flex flex-col gap-0.5 py-2">
          <span className="flex items-center justify-between gap-2">
            <span className="font-medium">{c.name}</span>
            <span className="text-xs text-muted-foreground">
              {COUPON_PHASE_LABEL[couponPhase(c, now)]}
            </span>
          </span>
          <span className="text-muted-foreground">
            {won(c.discountAmount)} 할인
            {c.minOrderAmount > 0 && ` · ${won(c.minOrderAmount)} 이상`} · 발급{" "}
            <span data-testid={`issued-${c.id}`}>
              {c.issuedQuantity.toLocaleString("ko-KR")}/{c.totalQuantity.toLocaleString("ko-KR")}
            </span>
            장 · 사용 {c.usedQuantity.toLocaleString("ko-KR")}장
          </span>
          <span className="text-xs text-muted-foreground">
            {formatTime(c.issueStartsAt)} ~ {formatTime(c.issueEndsAt)}{" "}
            {c.issueMethod === "SIGNUP" ? "가입하면 자동 지급" : "받기"} · {formatTime(c.expiresAt)}
            까지 사용
          </span>
        </li>
      ))}
    </ul>
  );
}

/** 쿠폰 관리 (ADR 0028): 만들기와 발급·사용 현황. 만든 쿠폰은 고치지 않는다 */
export function CouponsPage() {
  const queryClient = useQueryClient();

  async function create(formData: FormData): Promise<SubmitResult> {
    const input = parseCreateCouponInput(formData, new Date());
    if (!input.ok) {
      return { error: input.error };
    }
    const coupon = await createCoupon(input.value);
    await queryClient.invalidateQueries({ queryKey: ["admin-coupons"] });
    return { saved: `"${coupon.name}" 쿠폰을 만들었습니다. 사용자 쿠폰함에서 받을 수 있습니다.` };
  }

  return (
    <Page title="쿠폰 관리">
      <Section title="쿠폰 관리">
        <p className="text-sm text-muted-foreground">
          선착순 수량만큼만 발급됩니다. 신규가입 쿠폰은 가입한 회원에게 자동으로 주고 쿠폰함의 받을
          수 있는 쿠폰에는 나오지 않습니다. 쿠폰은 주문을 처리할 때 사용이 확정되고, 주문이
          실패하거나 모두 취소되면 돌려줍니다.
        </p>
        <CouponList />
      </Section>
      <Section title="쿠폰 만들기">
        <ActionForm label="쿠폰 만들기" submitLabel="만들기" resetOnSuccess onSubmit={create}>
          <Field name="name" label="쿠폰 이름" maxLength={NAME_MAX_LENGTH} />
          <Field name="discountAmount" label="할인액 (원)" numeric />
          <Field name="minOrderAmount" label="최소 주문 금액 (원)" numeric defaultValue="0" />
          <Field name="totalQuantity" label="수량 (장)" numeric />
          <Field
            name="issueDays"
            label="받을 수 있는 기간 (일)"
            numeric
            defaultValue="7"
            hint={`지금부터 1~${MAX_DAYS}일`}
          />
          <Field
            name="useDays"
            label="발급이 끝난 뒤 사용 기간 (일)"
            numeric
            defaultValue="7"
            hint="0 이면 받을 수 있는 기간이 끝날 때 함께 만료"
          />
        </ActionForm>
      </Section>
    </Page>
  );
}
