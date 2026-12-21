import { ApiError } from "@commerce/bff/api";
import { uuid } from "@commerce/bff/uuid";
import { Button } from "@commerce/ui/button";
import { useState } from "react";

import { submitPayment, type PaymentRejection } from "@/api/orders";
import { won } from "@/lib/products";

// 409 거절 이유별 안내 (ADR 0043). 어느 쪽이든 주문을 다시 읽어 지금 상태를 보여 준다
const REJECTION_MESSAGE: Record<PaymentRejection, string> = {
  NOT_AWAITING_PAYMENT:
    "이미 결제했거나 주문이 취소되어 결제할 수 없습니다. 주문 상태를 다시 확인합니다.",
  PAYMENT_KEY_MISMATCH: "이 주문은 이미 다른 결제가 접수되었습니다. 주문 상태를 다시 확인합니다.",
  AMOUNT_MISMATCH: "결제 금액이 주문과 달라 결제하지 못했습니다. 주문 정보를 다시 불러옵니다.",
};

function errorMessage(e: unknown): string {
  if (e instanceof ApiError) {
    if (e.status === 409) {
      const code = e.problem?.code as PaymentRejection | undefined;
      return (
        (code && REJECTION_MESSAGE[code]) ??
        "지금은 결제할 수 없습니다. 주문 상태를 다시 확인합니다."
      );
    }
    return e.message;
  }
  return "서버에 연결할 수 없습니다. 잠시 뒤 다시 시도해 주세요.";
}

/**
 * 결제 대기 중인 주문의 결제 (ADR 0043). 지금은 가짜 결제라 "테스트 결제" 버튼 하나로 임의의 결제 키를 낸다.
 * 토스 결제위젯(43-3)이 들어오면 이 자리를 바꾼다. 결과(접수·거절)는 주문·Saga 를 다시 읽어 보여 준다(onSettled)
 */
export function PaymentPanel({
  orderId,
  amount,
  onSettled,
}: {
  orderId: string;
  amount: number;
  /** 접수됐거나(200·202) 거절됐을 때(409) 부른다: 주문·Saga 를 다시 읽는다 */
  onSettled: () => void;
}) {
  const [pending, setPending] = useState(false);
  // 접수되면 Saga 가 결제로 넘어가 이 칸이 사라질 때까지 다시 누를 수 없다
  const [submitted, setSubmitted] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function pay() {
    setPending(true);
    setError(null);
    try {
      await submitPayment(orderId, { paymentKey: `test-${uuid()}`, amount });
      setSubmitted(true);
      onSettled();
    } catch (e) {
      setError(errorMessage(e));
      if (e instanceof ApiError && e.status === 409) {
        onSettled();
      }
    } finally {
      setPending(false);
    }
  }

  return (
    <section
      aria-label="결제하기"
      className="flex flex-col gap-2 rounded-md border-2 border-amber-500 p-3"
    >
      <h3 className="text-sm font-medium">결제를 기다리고 있습니다</h3>
      <p className="text-sm">
        결제할 금액 <span className="font-medium">{won(amount)}</span>
      </p>
      <p className="text-xs text-muted-foreground">
        테스트 결제입니다. 실제로 돈이 나가지 않습니다. 결제하지 않고 시간이 지나면 주문이 자동으로
        취소됩니다.
      </p>
      <Button
        size="sm"
        className="self-start"
        disabled={pending || submitted}
        onClick={() => void pay()}
      >
        {pending ? "결제 중..." : submitted ? "결제 요청함" : "테스트 결제"}
      </Button>
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
    </section>
  );
}
