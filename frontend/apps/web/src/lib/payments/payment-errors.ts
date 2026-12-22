import { ApiError } from "@commerce/bff/api";

import type { PaymentRejection } from "@/api/orders";

// 409 거절 이유별 안내 (ADR 0043). 어느 쪽이든 주문을 다시 읽어 지금 상태를 보여 준다
const REJECTION_MESSAGE: Record<PaymentRejection, string> = {
  NOT_AWAITING_PAYMENT:
    "이미 결제했거나 주문이 취소되어 결제할 수 없습니다. 주문 상태를 다시 확인합니다.",
  PAYMENT_KEY_MISMATCH: "이 주문은 이미 다른 결제가 접수되었습니다. 주문 상태를 다시 확인합니다.",
  AMOUNT_MISMATCH: "결제 금액이 주문과 달라 결제하지 못했습니다. 주문 정보를 다시 불러옵니다.",
};

export function paymentErrorMessage(e: unknown): string {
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
