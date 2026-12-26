import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { FormSkeleton } from "@commerce/ui/skeletons";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { type FormEvent, useId, useState } from "react";
import { Link } from "react-router";

import { getPaymentFaults, setPaymentFaults } from "@/api/admin";
import { Today } from "@/components/today";
import {
  FAULT_MODE_LABEL,
  FAULT_MODES,
  type FaultMode,
  type FaultSettings,
  MAX_DELAY_MILLIS,
  parseFaultInput,
} from "@/lib/fault-input";
import { failureMessage } from "@/lib/format";

/**
 * 입력은 제어 컴포넌트로 두고, 저장 뒤에도 고른 값이 그대로 보이게 한다(저장한 값 = 화면 값).
 * 서버 값이 바뀌면(다시 조회, 다른 관리자의 변경) 부모가 key 로 다시 마운트해 그 값으로 채운다.
 * 저장 결과 문구는 다시 마운트돼도 남게 부모가 들고 있다
 */
function FaultForm({
  current,
  saved,
  onSaved,
}: {
  current: FaultSettings;
  saved?: FaultSettings;
  onSaved: (settings: FaultSettings | undefined) => void;
}) {
  const queryClient = useQueryClient();
  const [mode, setMode] = useState<FaultMode>(current.mode);
  const [delay, setDelay] = useState(String(current.delayMillis));
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string>();
  const id = useId();

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending) {
      return;
    }
    const input = parseFaultInput(new FormData(event.currentTarget));
    if (!input.ok) {
      setError(input.error);
      return;
    }
    setPending(true);
    setError(undefined);
    try {
      const result = await setPaymentFaults(input.value);
      onSaved(result);
      queryClient.setQueryData(["payment-faults"], result);
    } catch (e) {
      onSaved(undefined);
      showError(failureMessage(e), "저장하지 못했습니다");
    } finally {
      setPending(false);
    }
  }

  return (
    <form onSubmit={onSubmit} className="flex flex-col gap-4">
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-1 text-sm font-medium">결제 결과</legend>
        {FAULT_MODES.map((m) => (
          <label key={m} className="flex items-center gap-2 text-sm">
            <input
              type="radio"
              name="mode"
              value={m}
              checked={mode === m}
              onChange={() => setMode(m)}
              required
            />
            {FAULT_MODE_LABEL[m]}
          </label>
        ))}
      </fieldset>
      <div className="flex flex-col gap-2">
        <Label htmlFor={`${id}-delay`}>지연 시간 (밀리초, 지연 후 승인일 때만)</Label>
        <Input
          id={`${id}-delay`}
          name="delayMillis"
          type="number"
          min={0}
          max={MAX_DELAY_MILLIS}
          step={1}
          value={delay}
          onChange={(e) => setDelay(e.target.value)}
          disabled={mode !== "DELAY"}
          className="w-40"
        />
        <p className="text-xs text-muted-foreground">
          결제사 응답은 3초까지 기다립니다. 그보다 늦으면 결과를 모르는 결제가 되어 결제사에 다시
          물어 확정하고, 끝내 응답이 없으면 주문을 취소하고 앞 단계를 되돌린 뒤 늦게 온 승인은
          자동으로 환불합니다.
        </p>
      </div>
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
      {saved && !error && (
        <p role="status" className="text-sm text-emerald-700 dark:text-emerald-400">
          저장했습니다: {FAULT_MODE_LABEL[saved.mode]}
          {saved.mode === "DELAY" && ` ${saved.delayMillis.toLocaleString("ko-KR")}밀리초`}
        </p>
      )}
      <Button type="submit" disabled={pending} className="self-start">
        {pending ? "저장 중..." : "저장"}
      </Button>
    </form>
  );
}

function PaymentFaults() {
  const faults = useQuery({ queryKey: ["payment-faults"], queryFn: getPaymentFaults });
  const [saved, setSaved] = useState<FaultSettings>();
  if (faults.isPending) {
    return <FormSkeleton fields={1} />;
  }
  if (faults.isError) {
    return <LoadError error={faults.error} retry={() => faults.refetch()} />;
  }
  return (
    <FaultForm
      key={`${faults.data.mode}:${faults.data.delayMillis}`}
      current={faults.data}
      saved={saved}
      onSaved={setSaved}
    />
  );
}

export function HomePage() {
  return (
    <Page>
      <Section title="오늘">
        <Today />
        <Link to="/stats" className="mt-2 self-start text-sm underline underline-offset-4">
          통계 자세히 보기
        </Link>
      </Section>
      <Section title="상품 관리">
        <p className="text-sm text-muted-foreground">
          상품 등록·이름·설명·카테고리·대표 이미지·가격·판매 상태를 바꾸고, 상품마다
          누가·언제·무엇을 바꿨는지 관리 이력을 봅니다.
        </p>
        <Link to="/products" className="self-start text-sm underline underline-offset-4">
          상품 관리로 가기
        </Link>
      </Section>
      <Section title="결제 결과 바꾸기">
        <p className="text-sm text-muted-foreground">
          가짜 결제사의 결과를 바꿔 결제 실패(포인트 환불 → 재고 해제 → 주문 취소)와 결제 지연을
          화면에서 재현합니다. 모든 사용자의 주문에 적용되니 확인한 뒤 &quot;정상 승인&quot;으로
          되돌려 주세요.
        </p>
        <PaymentFaults />
      </Section>
    </Page>
  );
}
