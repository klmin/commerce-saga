import { expect, test } from "@playwright/test";

import { login, payWithTestPayment, SEED_PRODUCT, signUp, WEB_URL } from "./helpers";

// 쿠폰 (ADR 0028, 시나리오 24): 관리자가 만든 쿠폰을 사용자가 받아 주문에 쓰면 Saga 가 재고 → 쿠폰 → 포인트 → 결제로 가고,
// 완료된 주문을 취소하면 마지막 취소 건에서 쿠폰을 돌려받는다. 실행마다 새 쿠폰(이름에 시각)과 새 사용자로 돈다

test("관리자가 만든 쿠폰을 사용자가 받아 주문에 쓰고, 주문을 취소하면 쿠폰을 돌려받는다", async ({
  page,
  browser,
}) => {
  await login(page, "admin");
  await page.getByRole("link", { name: "쿠폰 관리" }).click();
  await expect(page).toHaveURL(/\/coupons$/);

  const name = `e2e 쿠폰 ${Date.now().toString(36)}`;
  const create = page.getByRole("form", { name: "쿠폰 만들기" });
  await create.getByLabel("쿠폰 이름").fill(name);
  // 화면에서 먼저 거른다 (할인액 0)
  await create.getByLabel("할인액 (원)").fill("0");
  await create.getByRole("button", { name: "만들기" }).click();
  await expect(create.getByRole("alert")).toContainText("할인액은 1원 이상");
  await create.getByLabel("할인액 (원)").fill("3,000");
  await create.getByLabel("최소 주문 금액 (원)").fill("20000");
  await create.getByLabel("수량 (장)").fill("5");
  await create.getByRole("button", { name: "만들기" }).click();
  await expect(create.getByRole("status")).toContainText(`"${name}" 쿠폰을 만들었습니다`);
  await expect(
    page
      .getByRole("list", { name: "쿠폰 목록" })
      .getByRole("listitem")
      .filter({ hasText: "신규가입 축하 쿠폰" }),
  ).toContainText("가입하면 자동 지급");
  const adminRow = page
    .getByRole("list", { name: "쿠폰 목록" })
    .getByRole("listitem")
    .filter({ hasText: name });
  await expect(adminRow).toContainText("발급 0/5장");

  // 다른 브라우저(쿠키가 따로)에서 새 사용자로 가입해 사용자 화면에서 받고 주문
  const context = await browser.newContext({ baseURL: WEB_URL });
  const user = await context.newPage();
  await signUp(user);
  await expect(async () => {
    await user.reload();
    await expect(user.getByText("1,000P", { exact: true })).toBeVisible({ timeout: 1_000 });
  }).toPass({ timeout: 20_000 });

  // 가입하면 신규가입 쿠폰이 저절로 들어오고, 받을 수 있는 쿠폰에는 나오지 않는다 (ADR 0057)
  await user.goto("/coupons");
  await expect(async () => {
    await user.reload();
    await expect(
      user
        .getByRole("list", { name: "내 쿠폰" })
        .getByRole("listitem")
        .filter({ hasText: "신규가입 축하 쿠폰" }),
    ).toContainText("사용 가능", { timeout: 1_000 });
  }).toPass({ timeout: 20_000 });
  await expect(user.getByRole("button", { name: "신규가입 축하 쿠폰 받기" })).toHaveCount(0);

  await user.getByRole("button", { name: `${name} 받기` }).click();
  await expect(user.getByRole("button", { name: `${name} 받기` })).toHaveText("받음");
  const myRow = user
    .getByRole("list", { name: "내 쿠폰" })
    .getByRole("listitem")
    .filter({ hasText: name });
  await expect(myRow).toContainText("사용 가능");

  // 마우스 25,000 - 쿠폰 3,000 - 포인트 1,000 = 21,000
  await user.goto(`/orders/new?productId=${SEED_PRODUCT.mouse}`);
  await user
    .getByLabel("쿠폰")
    .selectOption({ label: `${name} (3,000원 할인 · 20,000원 이상 주문)` });
  await user.getByLabel("사용할 포인트").fill("1000");
  await expect(user.getByTestId("coupon-discount")).toHaveText("-3,000원");
  await expect(user.getByText("21,000원")).toBeVisible();
  await user.getByRole("button", { name: "주문하기" }).click();

  await expect(user).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  // 쿠폰·포인트를 빼고 낼 21,000원은 결제 대기에서 사용자가 결제한다 (ADR 0043)
  await payWithTestPayment(user);
  await expect(user.getByTestId("saga-state")).toHaveText("완료", { timeout: 20_000 });
  const steps = user.getByRole("list", { name: "주문 처리 단계" }).getByRole("listitem");
  await expect(steps).toHaveCount(5);
  await expect(steps.nth(1)).toContainText("쿠폰 사용");
  for (const step of await steps.all()) {
    await expect(step).toHaveAttribute("data-status", "done");
  }
  await expect(
    user.getByRole("list", { name: "주문 처리 기록" }).getByText("쿠폰 사용됨", { exact: true }),
  ).toBeVisible();
  await expect(user.getByTestId("coupon-discount")).toHaveText("-3,000원");
  await expect(user.getByText("21,000원")).toBeVisible();

  await user.goto("/coupons");
  await expect(myRow).toContainText("사용함");
  await page.reload();
  await expect(adminRow).toContainText("발급 1/5장");
  await expect(adminRow).toContainText("사용 1장");

  // 완료된 주문 취소: 결제 환불 → 포인트 환불 → 쿠폰 복원 → 재고 반환
  await user.goBack();
  await expect(user.getByTestId("saga-state")).toHaveText("완료");
  await user.getByRole("button", { name: "주문 취소" }).click();
  await expect(user.getByText("쓴 쿠폰도 돌려받습니다.")).toBeVisible();
  await user.getByRole("button", { name: "취소하기" }).click();
  await expect(user.getByTestId("saga-state")).toHaveText("취소", { timeout: 30_000 });
  await expect(steps.nth(1)).toHaveAttribute("data-status", "undone");
  await expect(steps.nth(1)).toContainText("쿠폰 복원");
  await expect(
    user.getByRole("list", { name: "주문 처리 기록" }).getByText("쿠폰 복원됨", { exact: true }),
  ).toBeVisible();

  await user.goto("/coupons");
  await expect(myRow).toContainText("사용 가능");
  await context.close();
});
