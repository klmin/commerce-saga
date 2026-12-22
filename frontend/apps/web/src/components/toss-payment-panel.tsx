import { Button } from "@commerce/ui/button";
import {
  ANONYMOUS,
  loadTossPayments,
  type TossPaymentsPayment,
  type TossPaymentsWidgets,
} from "@tosspayments/tosspayments-sdk";
import { type ReactNode, useEffect, useId, useRef, useState } from "react";

import { won } from "@/lib/products";
import { tossIntegration } from "@/lib/payments/toss-keys";
import { paymentReturnUrls } from "@/lib/payments/toss-return";

type TossCheckoutProps = {
  clientKey: string;
  orderId: string;
  orderName: string;
  amount: number;
};

// 토스 결제 요청 오류 중 구매자가 결제창을 닫은 경우. 오류가 아니라 안내만 한다
const USER_CANCEL = "USER_CANCEL";
// 주문명은 토스 한도(100자)까지
const ORDER_NAME_MAX_LENGTH = 100;

/**
 * 토스 결제 (ADR 0043). 클라이언트 키 종류로 결제위젯(test_gck_) 또는 결제창(test_ck_)을 쓴다({@link tossIntegration}).
 * 어느 쪽이든 인증이 끝나면 토스가 돌아오는 주소(/orders/:id/payment/success·fail)로 보내고, 승인은 서버가 하므로
 * 화면은 비밀 키를 모른다. 구매자는 비회원(ANONYMOUS)으로 넘긴다: 사용자 id 를 토스에 보내지 않는다
 */
export function TossPaymentPanel(props: TossCheckoutProps) {
  return tossIntegration(props.clientKey) === "widget" ? (
    <TossWidgetCheckout {...props} />
  ) : (
    <TossWindowCheckout {...props} />
  );
}

function paymentRequest(orderId: string, orderName: string) {
  return {
    orderId,
    orderName: orderName.slice(0, ORDER_NAME_MAX_LENGTH),
    ...paymentReturnUrls(orderId),
  };
}

function requestFailureText(e: unknown, fallback: string): string {
  const code = (e as { code?: unknown } | null)?.code;
  return code === USER_CANCEL ? "결제를 취소했습니다. 다시 결제할 수 있습니다." : fallback;
}

/** 결제창: 버튼을 누르면 토스 결제창(카드·간편결제)이 뜨고, 결제수단·약관은 그 안에서 고른다 */
function TossWindowCheckout({ clientKey, orderId, orderName, amount }: TossCheckoutProps) {
  const [requesting, setRequesting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // 열린 결제창. 화면을 떠나면(뒤로 가기·결제 대기가 끝나 칸이 사라짐) 닫는다: SDK 가 띄운 창은 화면과 따로 남는다
  const payment = useRef<TossPaymentsPayment | null>(null);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      void payment.current?.destroy().catch(() => {});
      payment.current = null;
    };
  }, []);

  async function pay() {
    setRequesting(true);
    setError(null);
    try {
      const toss = await loadTossPayments(clientKey);
      // SDK 를 불러오는 사이에 화면을 떠났으면 열지 않는다
      if (!mounted.current) {
        return;
      }
      payment.current = toss.payment({ customerKey: ANONYMOUS });
      await payment.current.requestPayment({
        method: "CARD",
        amount: { currency: "KRW", value: amount },
        ...paymentRequest(orderId, orderName),
      });
    } catch (e) {
      if (!mounted.current) {
        return; // 떠나며 닫은 결제창(PaymentRequestAbortedError)
      }
      // 리다이렉트 전 오류(입력값·키 등) 또는 구매자가 결제창을 닫음
      setError(requestFailureText(e, "결제창을 열지 못했습니다. 잠시 뒤 다시 시도해 주세요."));
      setRequesting(false);
    }
  }

  return (
    <TossCheckoutSection amount={amount} error={error}>
      <Button size="sm" className="self-start" disabled={requesting} onClick={() => void pay()}>
        {requesting ? "결제창 여는 중..." : "카드·간편결제로 결제하기"}
      </Button>
    </TossCheckoutSection>
  );
}

/** 결제위젯: 결제수단·약관을 화면 안에 그리고, 결제하기를 누르면 고른 수단의 결제창으로 간다 */
function TossWidgetCheckout({ clientKey, orderId, orderName, amount }: TossCheckoutProps) {
  // 같은 화면에 두 번 그려져도(StrictMode) 자리가 겹치지 않게
  const id = useId().replace(/[^a-zA-Z0-9_-]/g, "");
  const methodsId = `toss-methods-${id}`;
  const agreementId = `toss-agreement-${id}`;
  const [widgets, setWidgets] = useState<TossPaymentsWidgets | null>(null);
  const [requesting, setRequesting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    // 비동기 초기화 도중에 정리될 수 있다(StrictMode·금액 변경). 단계마다 확인하고, 정리 뒤에 그려진 위젯은 바로 없앤다
    let cancelled = false;
    const rendered: { destroy: () => Promise<void> }[] = [];
    const destroy = (r: { destroy: () => Promise<void> }) => void r.destroy().catch(() => {});
    // 그려진 위젯은 하나씩 기록한다: 다른 하나가 실패해도(Promise.all 거절) 정리할 수 있게.
    // 이미 정리된 뒤에 그려지면 바로 없앤다
    const track = async <T extends { destroy: () => Promise<void> }>(rendering: Promise<T>) => {
      const r = await rendering;
      if (cancelled) {
        destroy(r);
      } else {
        rendered.push(r);
      }
      return r;
    };
    (async () => {
      const toss = await loadTossPayments(clientKey);
      if (cancelled) {
        return;
      }
      const w = toss.widgets({ customerKey: ANONYMOUS });
      await w.setAmount({ currency: "KRW", value: amount });
      if (cancelled) {
        return;
      }
      await Promise.all([
        track(w.renderPaymentMethods({ selector: `#${methodsId}`, variantKey: "DEFAULT" })),
        track(w.renderAgreement({ selector: `#${agreementId}`, variantKey: "AGREEMENT" })),
      ]);
      if (cancelled) {
        return;
      }
      setWidgets(w);
    })().catch(() => {
      if (!cancelled) {
        setError("결제창을 불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.");
      }
    });
    return () => {
      cancelled = true;
      rendered.splice(0).forEach(destroy);
    };
  }, [clientKey, amount, methodsId, agreementId]);

  async function pay() {
    if (!widgets) {
      return;
    }
    setRequesting(true);
    setError(null);
    try {
      await widgets.requestPayment(paymentRequest(orderId, orderName));
    } catch (e) {
      // 리다이렉트 전 오류(입력값 등). 결제창을 닫은 경우도 여기로 온다
      setError(requestFailureText(e, "결제를 시작하지 못했습니다. 결제수단을 확인해 주세요."));
      setRequesting(false);
    }
  }

  return (
    <TossCheckoutSection amount={amount} error={error}>
      <div id={methodsId} />
      <div id={agreementId} />
      <Button
        size="sm"
        className="self-start"
        disabled={!widgets || requesting}
        onClick={() => void pay()}
      >
        {!widgets && !error
          ? "결제창 준비 중..."
          : requesting
            ? "결제창으로 이동 중..."
            : "결제하기"}
      </Button>
    </TossCheckoutSection>
  );
}

function TossCheckoutSection({
  amount,
  error,
  children,
}: {
  amount: number;
  error: string | null;
  children: ReactNode;
}) {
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
        토스페이먼츠 테스트 결제입니다. 실제로 돈이 나가지 않습니다. 결제하지 않고 시간이 지나면
        주문이 자동으로 취소됩니다.
      </p>
      {children}
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
    </section>
  );
}
