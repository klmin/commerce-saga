import { expect, type Page, test } from "@playwright/test";

import { DEV_PASSWORD, expectSignedIn, SEED_PRODUCT, signUpFresh } from "./helpers";

// 상품 카드·상세 (후속 9-5b, ADR 0021). 시드 상품은 카테고리·시드 이미지(SVG)가 있다
const products = (page: Page) =>
  page.getByRole("list", { name: "상품 목록" }).getByRole("listitem");

test("로그인하지 않아도 상품을 보고, 장바구니에 담으려면 로그인하고 보던 상품으로 돌아온다", async ({
  page,
}) => {
  await page.goto("/");
  await products(page).getByRole("link", { name: "무선 마우스" }).click();
  await expect(page.getByRole("heading", { level: 1, name: "무선 마우스" })).toBeVisible();
  await expect(page.getByTestId("detail-stock")).not.toHaveText("재고 확인 중");
  // 상세 설명과 상품 정보 표 (ADR 0047, 시드 내용)
  await expect(page.getByRole("region", { name: "상세 설명" })).toContainText("무선 마우스입니다");
  const specs = page.getByRole("region", { name: "상품 정보" });
  await expect(specs.getByRole("term").filter({ hasText: "색상" })).toBeVisible();
  await expect(specs.getByRole("definition").filter({ hasText: "블랙" })).toBeVisible();

  await page.getByRole("button", { name: "바로 주문" }).click();
  await expect(page).toHaveURL(/\/signin/);
  // 로그인하지 않기로 하고 뒤로 가면 보던 상품
  await page.goBack();
  await expect(page.getByRole("heading", { level: 1, name: "무선 마우스" })).toBeVisible();

  await page.getByRole("button", { name: "장바구니 담기" }).click();
  await expect(page).toHaveURL(/\/signin/);
  await page.getByLabel("아이디").fill("user1");
  await page.getByLabel("비밀번호", { exact: true }).fill(DEV_PASSWORD);
  await page.getByRole("button", { name: "로그인" }).click();
  await expectSignedIn(page);
  await expect(page).toHaveURL(new RegExp(`/products/${SEED_PRODUCT.mouse}$`));
});

test("카드에서 상세로 가서 수량을 정해 장바구니에 담거나 바로 주문한다", async ({ page }) => {
  await signUpFresh(page);
  const card = products(page).filter({ hasText: "무선 마우스" });
  await expect(card.getByText("디지털")).toBeVisible();
  await card.getByRole("link", { name: "무선 마우스" }).click();
  await expect(page).toHaveURL(new RegExp(`/products/${SEED_PRODUCT.mouse}$`));

  await expect(page.getByRole("heading", { level: 1, name: "무선 마우스" })).toBeVisible();
  await expect(page.getByTestId("detail-price")).toHaveText(/^[\d,]+원$/);
  await expect(page.getByTestId("detail-stock")).not.toHaveText("재고 확인 중");
  // 시드 이미지가 Gateway /api 로 실제로 그려진다
  const image = page.getByRole("img", { name: "무선 마우스" });
  await expect(image).toHaveAttribute("src", /^\/api\/products\/[0-9a-f-]{36}\/images\//);
  await expect
    .poll(() => image.evaluate((img: HTMLImageElement) => img.naturalWidth))
    .toBeGreaterThan(0);

  // 잘못된 수량은 화면에서 막는다
  const quantity = page.getByLabel("수량");
  await quantity.fill("0");
  await page.getByRole("button", { name: "장바구니 담기" }).click();
  await expect(page.getByRole("alert")).toContainText("수량은 1 ~ 1,000");

  await quantity.fill("2");
  await page.getByRole("button", { name: "장바구니 담기" }).click();
  await expect(page).toHaveURL(/\/cart$/);
  await expect(page.getByLabel("무선 마우스 수량")).toHaveValue("2");
  await expect(
    page.getByRole("banner").getByRole("link", { name: "장바구니 (1개)" }),
  ).toBeVisible();

  // 바로 주문: 주문 화면이 그 수량으로 열린다
  await page.goto(`/products/${SEED_PRODUCT.mouse}`);
  await page.getByLabel("수량").fill("3");
  await page.getByRole("button", { name: "바로 주문" }).click();
  await expect(page).toHaveURL(
    new RegExp(`/orders/new[?]productId=${SEED_PRODUCT.mouse}&quantity=3$`),
  );
  await expect(page.getByLabel("무선 마우스 수량")).toHaveValue("3");
  // 고른 상품만 보인다
  await expect(page.getByRole("list", { name: "주문 상품" }).getByRole("listitem")).toHaveCount(1);
});

test("품절 상품 상세는 품절로 보이고, 없는 상품은 찾을 수 없다", async ({ page }) => {
  await signUpFresh(page);
  await page.goto(`/products/${SEED_PRODUCT.monitorArm}`);
  await expect(page.getByRole("heading", { level: 1, name: "단종 모니터암" })).toBeVisible();
  await expect(page.getByTestId("detail-stock")).toHaveText("품절");
  await expect(page.getByText("품절된 상품은 주문할 수 없습니다.")).toBeVisible();
  // 품절이면 바로 주문을 막는다 (ADR 0025). 장바구니 담기는 된다
  await expect(page.getByRole("button", { name: "바로 주문" })).toBeDisabled();
  await expect(page.getByRole("button", { name: "장바구니 담기" })).toBeEnabled();

  await page.goto("/products/01a20000-0000-7000-8000-000000000000");
  await expect(page.getByRole("heading", { name: "페이지를 찾을 수 없습니다" })).toBeVisible();
  await page.goto("/products/not-a-uuid");
  await expect(page.getByRole("heading", { name: "페이지를 찾을 수 없습니다" })).toBeVisible();
});

// 재입고 알림 (ADR 0026): 품절 상세에서 신청하면 "신청됨", 알림 화면의 신청 목록에 보이고 취소하면 빠진다.
// 입고 → 알림이 오는 흐름은 시나리오 23(smoke-restock-notification.sh)이 본다
test("품절 상품에 재입고 알림을 신청하고, 알림 화면에서 취소한다", async ({ page }) => {
  await signUpFresh(page);
  await page.goto(`/products/${SEED_PRODUCT.monitorArm}`);
  const restock = page.getByTestId("restock");
  await restock.getByRole("button", { name: "재입고 알림 신청" }).click();
  await expect(restock.getByText("재입고 알림 신청됨")).toBeVisible();

  await page.goto("/notifications");
  const subscriptions = page.getByRole("list", { name: "재입고 알림 신청" });
  await expect(subscriptions.getByRole("link", { name: "단종 모니터암" })).toBeVisible();
  await subscriptions.getByRole("button", { name: "신청 취소" }).click();
  await expect(page.getByText("신청한 재입고 알림이 없습니다.")).toBeVisible();

  await page.goto(`/products/${SEED_PRODUCT.monitorArm}`);
  await expect(restock.getByRole("button", { name: "재입고 알림 신청" })).toBeVisible();
});
