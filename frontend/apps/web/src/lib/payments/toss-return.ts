import { basePath } from "@commerce/bff/base";

// 토스 결제창에서 돌아오는 주소 (ADR 0043). 결과는 쿼리로 온다
//   성공: ?paymentType=NORMAL&orderId=…&paymentKey=…&amount=…  → 서버에 결제 인증을 보낸다(승인은 서버가)
//   실패: ?code=…&message=…&orderId=…                         → 주문은 그대로 결제 대기, 다시 결제할 수 있다

const PAYMENT_KEY_MAX_LENGTH = 200;

export function paymentReturnUrls(
  orderId: string,
  origin: string = window.location.origin,
  base: string = basePath(),
): { successUrl: string; failUrl: string } {
  const path = `${origin}${base}orders/${encodeURIComponent(orderId)}/payment`;
  return { successUrl: `${path}/success`, failUrl: `${path}/fail` };
}

export type PaymentReturn = { paymentKey: string; amount: number };

/**
 * 성공 쿼리를 읽는다. 다른 주문의 결과이거나 값이 이상하면 null. 금액이 주문과 같은지는 서버가 다시 본다(AMOUNT_MISMATCH)
 */
export function parsePaymentSuccess(
  params: URLSearchParams,
  orderId: string,
): PaymentReturn | null {
  const paymentKey = params.get("paymentKey") ?? "";
  const amount = Number(params.get("amount"));
  if (params.get("orderId") !== orderId) {
    return null;
  }
  if (!paymentKey || paymentKey.length > PAYMENT_KEY_MAX_LENGTH) {
    return null;
  }
  if (!Number.isSafeInteger(amount) || amount <= 0) {
    return null;
  }
  return { paymentKey, amount };
}

// 사용자가 결제창을 닫은 경우. 오류가 아니라 안내만 한다
const USER_CANCELED = "PAY_PROCESS_CANCELED";

/** 실패 안내. 토스가 준 문구는 그대로 보이되(텍스트로만), 결제창을 닫은 경우는 따로 */
export function paymentFailureText(params: URLSearchParams): string {
  if (params.get("code") === USER_CANCELED) {
    return "결제를 취소했습니다.";
  }
  const message = params.get("message")?.trim();
  return message ? `결제하지 못했습니다: ${message}` : "결제하지 못했습니다.";
}
