import { expect, test } from "@playwright/test";

import { login, payWithTestPayment, SEED_PRODUCT, signUp, WEB_URL } from "./helpers";

// 매출 통계 (ADR 0049): 새 회원의 주문이 총·물품별·계정별 매출에 들어가고, 취소가 끝나면 그 회원의 매출에서 빠진다
test("주문하면 통계에 들어가고 취소하면 환불로 빠진다", async ({ page, browser }) => {
  const context = await browser.newContext({ baseURL: WEB_URL });
  const user = await context.newPage();
  await signUp(user);
  await expect(
    user.getByRole("banner").getByRole("button", { name: "로그인 / 회원가입" }),
  ).toHaveCount(0);
  const me = (await (await user.request.get("/api/me")).json()) as {
    userId: string;
    nickname: string;
  };
  await user.goto(`/orders/new?productId=${SEED_PRODUCT.mouse}`);
  await user.getByRole("button", { name: "주문하기" }).click();
  await expect(user).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  await payWithTestPayment(user);
  await expect(user.getByTestId("saga-state")).toHaveText("완료", { timeout: 20_000 });

  await login(page, "admin");
  await expect(page.getByTestId("today-orders")).toHaveText(/^[1-9][\d,]*건$/);
  await page.getByRole("link", { name: "통계", exact: true }).click();
  await expect(page.getByTestId("sales-today")).toHaveText(/원$/);
  // 방금 방문하고 샀으므로 0 보다 크다 (ADR 0056)
  await expect(page.getByTestId("conversion-today")).toHaveText(/^(?!0\.0)[\d,]+\.\d%$/);

  // 물품 → 산 회원 → 그 회원의 주문
  await page.goto(`/stats/products/${SEED_PRODUCT.mouse}`);
  await expect(page.getByText("무선 마우스")).toBeVisible();
  await page.goto(`/stats/customers/${me.userId}`);
  await expect(page.getByText(`${me.nickname} 님의 주문`)).toBeVisible();
  const order = page.getByRole("list", { name: "주문" }).getByRole("listitem").first();
  await expect(order).toContainText("무선 마우스 1개");
  await expect(order).toContainText("결제 25,000원");
  const sales = async () => {
    const res = await page.request.get(
      `/api/admin/sales/products/${SEED_PRODUCT.mouse}/buyers?size=100`,
    );
    const { items } = (await res.json()) as {
      items: { userId: string; paid: number; refunded: number }[];
    };
    const mine = items.find((b) => b.userId === me.userId);
    return mine && [mine.paid, mine.refunded];
  };
  expect(await sales()).toEqual([25_000, 0]);

  await user.getByRole("button", { name: "주문 취소" }).click();
  await user.getByRole("button", { name: "취소하기" }).click();
  await expect(user.getByTestId("saga-state")).toHaveText("취소", { timeout: 30_000 });
  expect(await sales()).toEqual([25_000, 25_000]);
  await context.close();
});
