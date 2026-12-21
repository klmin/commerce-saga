import { z } from "zod";

import { api } from "@commerce/bff/api";

// 결제창 설정 (ADR 0043). 서버가 결제 승인에 쓰는 PG 를 그대로 알려 준다: fake 면 테스트 결제 버튼, toss 면 토스 결제위젯
const checkoutConfig = z.discriminatedUnion("gateway", [
  z.object({ gateway: z.literal("fake") }),
  z.object({ gateway: z.literal("toss"), clientKey: z.string().min(1) }),
]);

export type CheckoutConfig = z.infer<typeof checkoutConfig>;

export async function getCheckoutConfig(): Promise<CheckoutConfig> {
  return checkoutConfig.parse(await api<unknown>("/api/payments/checkout"));
}
