import { Button } from "@commerce/ui/button";
import { Page } from "@commerce/ui/page";
import { useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router";

import { submitPayment } from "@/api/orders";
import type { Processing } from "@/components/processing-notice";
import { paymentErrorMessage } from "@/lib/payments/payment-errors";
import { parsePaymentSuccess, paymentFailureText } from "@/lib/payments/toss-return";

function BackToOrder({ orderId, label }: { orderId: string; label: string }) {
  return (
    <Button variant="outline" asChild className="self-start">
      <Link to={`/orders/${encodeURIComponent(orderId)}`}>{label}</Link>
    </Button>
  );
}

/**
 * 토스 결제창에서 성공으로 돌아옴 (ADR 0043): 결제 인증(paymentKey·금액)을 서버에 한 번 보내고 주문 화면으로.
 * 승인은 서버가 Saga 로 한다. 새로고침으로 다시 보내도 같은 키라 서버가 같은 답(200)을 준다
 */
export function PaymentSuccessPage() {
  const { orderId = "" } = useParams();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [error, setError] = useState<string | null>(null);
  // StrictMode 의 두 번 실행에도 한 번만 보낸다
  const sent = useRef(false);
  const result = parsePaymentSuccess(params, orderId);

  useEffect(() => {
    if (!result || sent.current) {
      return;
    }
    sent.current = true;
    submitPayment(orderId, result)
      .then(async () => {
        await queryClient.invalidateQueries({ queryKey: ["order", orderId] });
        // 승인 결과가 날 때까지 주문 화면이 같은 안내를 이어서 보인다
        void navigate(`/orders/${encodeURIComponent(orderId)}`, {
          replace: true,
          state: { processing: "payment" satisfies Processing },
        });
      })
      .catch((e: unknown) => setError(paymentErrorMessage(e)));
  }, [orderId, result, navigate, queryClient]);

  if (!result) {
    return (
      <Page title="결제">
        <h1 className="text-xl font-semibold">결제 결과를 확인할 수 없습니다</h1>
        <p role="alert" className="text-sm text-destructive">
          결제창에서 돌아온 정보가 이 주문과 맞지 않습니다.
        </p>
        <BackToOrder orderId={orderId} label="주문 보기" />
      </Page>
    );
  }
  return (
    <Page title="결제">
      <h1 className="text-xl font-semibold">
        {error ? "결제를 확인하지 못했습니다" : "결제를 확인하고 있습니다"}
      </h1>
      {error ? (
        <>
          <p role="alert" className="text-sm text-destructive">
            {error}
          </p>
          <BackToOrder orderId={orderId} label="주문 보기" />
        </>
      ) : (
        <p className="text-sm text-muted-foreground">잠시만 기다려 주세요.</p>
      )}
    </Page>
  );
}

/** 토스 결제창에서 실패·취소로 돌아옴: 주문은 결제 대기 그대로라 다시 결제할 수 있다 (ADR 0043 2절) */
export function PaymentFailPage() {
  const { orderId = "" } = useParams();
  const [params] = useSearchParams();
  return (
    <Page title="결제">
      <h1 className="text-xl font-semibold">결제가 끝나지 않았습니다</h1>
      <p role="alert" className="text-sm text-destructive">
        {paymentFailureText(params)}
      </p>
      <p className="text-sm text-muted-foreground">
        주문은 그대로 결제를 기다립니다. 시간이 지나면 자동으로 취소됩니다.
      </p>
      <BackToOrder orderId={orderId} label="주문으로 돌아가 다시 결제" />
    </Page>
  );
}
