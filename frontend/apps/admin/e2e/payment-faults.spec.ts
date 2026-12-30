import { expect, type Page, test } from "@playwright/test";

import {
  login,
  payWithTestPayment,
  SEED_PRODUCT,
  signUp,
  waitForWelcomePoints,
  WEB_URL,
} from "./helpers";

// 결제 장애 주입은 모든 주문에 걸리므로 끝에 반드시 정상 승인으로 되돌린다

async function setFault(page: Page, label: RegExp) {
  await page.goto("/");
  await page.getByLabel(label).check();
  await page.getByRole("button", { name: "저장" }).click();
  await expect(page.getByRole("status").filter({ hasText: "저장했습니다" })).toBeVisible();
}

test("관리자가 결제 거절을 주입하면 사용자 주문이 결제 단계에서 실패하고 포인트·재고를 되돌린다", async ({
  page,
  browser,
}) => {
  await login(page, "admin");
  try {
    await setFault(page, /거절/);
    // 새로 연 화면도 저장한 값을 보여 준다
    await page.reload();
    await expect(page.getByLabel(/거절/)).toBeChecked();

    // 다른 브라우저(쿠키가 따로)에서 새 사용자로 가입해 사용자 화면에서 주문
    const context = await browser.newContext({ baseURL: WEB_URL });
    const user = await context.newPage();
    await signUp(user);
    await waitForWelcomePoints(user);

    await user.goto(`/orders/new?productId=${SEED_PRODUCT.mouse}`);
    await user.getByLabel("사용할 포인트").fill("300");
    await user.getByRole("button", { name: "주문하기" }).click();
    // 결제 대기에서 사용자가 결제해야 결제 서비스(거절 주입)까지 간다 (ADR 0043)
    await payWithTestPayment(user);
    await expect(user.getByTestId("saga-state")).toHaveText("취소", { timeout: 20_000 });
    await expect(
      user.getByRole("list", { name: "주문 처리 기록" }).getByText("결제 실패", { exact: true }),
    ).toBeVisible();
    await expect(
      user
        .getByRole("list", { name: "주문 처리 기록" })
        .getByText("포인트 환불됨", { exact: true }),
    ).toBeVisible();
    await expect(
      user.getByRole("list", { name: "주문 처리 기록" }).getByText("재고 해제됨", { exact: true }),
    ).toBeVisible();

    await user.goto("/payments");
    await expect(user.getByRole("main").getByRole("listitem").first()).toContainText("결제 거절");
    await user.goto("/points");
    await expect(user.getByText("1,000P", { exact: true })).toBeVisible();
    await expect(user.getByRole("main").getByRole("listitem").first()).toContainText("환불됨");
    await context.close();
  } finally {
    await setFault(page, /정상 승인/);
  }
  await expect(page.getByLabel(/정상 승인/)).toBeChecked();
});

test("관리자가 아니면 메뉴 없이 안내만 보이고, 다른 계정으로 로그인할 수 있다", async ({
  page,
}) => {
  await login(page, "user1");
  await expect(page.getByRole("heading", { name: "관리자만 볼 수 있는 화면입니다" })).toBeVisible();
  await expect(page.getByText("결제 결과 바꾸기")).toHaveCount(0);
  await expect(page.getByRole("banner").getByRole("navigation")).toHaveCount(0);

  await page.getByRole("button", { name: "다른 계정으로 로그인" }).click();
  await expect(page).toHaveURL(/\/signin/);
});

test("관리자가 아니면 안내에서 로그인된 채 쇼핑몰로 갈 수 있다", async ({ page }) => {
  await login(page, "user1");
  await page.getByRole("link", { name: "쇼핑몰로 가기" }).click();
  await expect(page).toHaveURL(`${WEB_URL}/`);
  await expect(page.getByRole("banner").getByRole("button", { name: "로그아웃" })).toBeVisible();
});
