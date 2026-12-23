import { useQuery } from "@tanstack/react-query";

import { getCheckoutConfig } from "@/api/checkout";
import { PaymentPanel } from "@/components/payment-panel";
import { TossPaymentPanel } from "@/components/toss-payment-panel";

/** 결제 대기 주문의 결제 칸 (ADR 0043): 서버가 쓰는 PG 에 따라 테스트 결제 버튼 또는 토스(키 종류로 결제위젯·결제창) */
export function CheckoutPanel({
  orderId,
  orderName,
  amount,
  onSettled,
}: {
  orderId: string;
  orderName: string;
  amount: number;
  onSettled: (accepted: boolean) => void;
}) {
  // 설정은 서버가 떠 있는 동안 바뀌지 않는다
  const config = useQuery({
    queryKey: ["checkout-config"],
    queryFn: getCheckoutConfig,
    staleTime: Infinity,
  });

  if (config.isPending) {
    return <p className="text-sm text-muted-foreground">결제 준비 중...</p>;
  }
  if (config.isError) {
    return (
      <p role="alert" className="text-sm text-destructive">
        결제 정보를 불러오지 못했습니다. 잠시 뒤 새로고침해 주세요.
      </p>
    );
  }
  return config.data.gateway === "toss" ? (
    <TossPaymentPanel
      clientKey={config.data.clientKey}
      orderId={orderId}
      orderName={orderName}
      amount={amount}
    />
  ) : (
    <PaymentPanel orderId={orderId} amount={amount} onSettled={onSettled} />
  );
}
