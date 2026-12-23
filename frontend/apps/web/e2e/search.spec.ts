import { expect, type Page, test } from "@playwright/test";

import { login, SEED_PRODUCT } from "./helpers";

// 상품 검색 (후속 4-2c, ADR 0010). product-cdc 커넥터 → search-service → Elasticsearch 가 떠 있어야 한다.
const products = (page: Page) =>
  page.getByRole("list", { name: "상품 목록" }).getByRole("listitem");

test("검색어로 상품을 찾고, 조건은 URL 에 남으며, 초기화로 전체 목록에 돌아간다", async ({
  page,
}) => {
  await login(page);
  await expect(products(page).filter({ hasText: "무선 키보드" })).toBeVisible();

  // 헤더 검색창 (후속 9-5a)
  const search = page.getByRole("search", { name: "상품 검색" });
  await search.getByLabel("상품 검색어").fill("마우");
  await search.getByRole("button", { name: "검색" }).click();
  await expect(page).toHaveURL(/[?&]q=%EB%A7%88%EC%9A%B0/);

  // 색인은 CDC 로 들어와 처음 몇 초는 비어 있을 수 있다
  await expect(async () => {
    await page.reload();
    await expect(products(page).filter({ hasText: "무선 마우스" })).toBeVisible({ timeout: 1_000 });
  }).toPass({ timeout: 30_000 });
  await expect(products(page).filter({ hasText: "무선 키보드" })).toHaveCount(0);
  await expect(page.getByText(/검색 결과 1개/)).toBeVisible();

  // 검색 결과에서 바로 주문 화면으로 (가격은 주문 때 다시 확인)
  await expect(
    products(page).filter({ hasText: "무선 마우스" }).getByRole("link", { name: "주문" }),
  ).toHaveAttribute("href", `/orders/new?productId=${SEED_PRODUCT.mouse}`);

  await page.getByRole("link", { name: "초기화" }).click();
  await expect(page).toHaveURL(/\/$/);
  await expect(products(page).filter({ hasText: "무선 키보드" })).toBeVisible();
  // 전체로 돌아오면 헤더 검색창도 비워진다
  await expect(search.getByLabel("상품 검색어")).toHaveValue("");
});

test("가격 범위와 정렬", async ({ page }) => {
  await login(page);
  await page.goto("/?minPrice=15000&maxPrice=30000&sort=price-asc");

  await expect(async () => {
    await page.reload();
    await expect(page.getByText(/검색 결과 2개/)).toBeVisible({ timeout: 1_000 });
  }).toPass({ timeout: 30_000 });
  // 시드: USB-C 허브 18,000 < 무선 마우스 25,000 (다른 시나리오가 가격을 바꿨다 돌려놓는다)
  const names = await products(page).getByRole("heading").allTextContents();
  expect(names).toEqual(["USB-C 허브", "무선 마우스"]);
  await expect(page.getByLabel("정렬")).toHaveValue("price-asc");

  // 초기화하면 조건도 비워진다 (같은 페이지 안 이동에서 비제어 입력이 남지 않게)
  await page.getByRole("link", { name: "초기화" }).click();
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByLabel("정렬")).toHaveValue("relevance");
  await expect(page.getByLabel("최소 가격")).toHaveValue("");

  // 가격대를 바로 고르고, 적용된 조건에서 뺀다
  await page.getByRole("button", { name: "10,000원 ~ 30,000원", exact: true }).click();
  await expect(page).toHaveURL(/minPrice=10000&maxPrice=30000/);
  await page
    .getByRole("group", { name: "적용된 조건" })
    .getByRole("button", { name: /10,000원 ~ 30,000원/ })
    .click();
  await expect(page).toHaveURL(/\/$/);
});

// 품절 검색 읽기 모델 (ADR 0025): 목록은 검색 결과의 inStock 으로 품절을 보이고(상품마다 재고를 묻지 않음), 품절 주문을 막는다.
// 품절 제외를 켜면 빠진다. 재고 0 인 시드(모니터암)는 재고 이벤트가 없어도 품절, 재고 있는 시드는 inventory 의 처음 알림으로 구매 가능
test("목록은 품절을 보이고 주문을 막으며, 품절 제외로 뺄 수 있다", async ({ page }) => {
  await login(page);
  const arm = () => products(page).filter({ hasText: "단종 모니터암" });
  const keyboard = () => products(page).filter({ hasText: "무선 키보드" });

  await expect(async () => {
    await page.reload();
    await expect(keyboard()).toContainText("구매 가능", { timeout: 1_000 });
  }).toPass({ timeout: 30_000 });
  await expect(arm()).toContainText("품절");
  await expect(arm().getByRole("button", { name: "품절" })).toBeDisabled();
  await expect(arm().getByRole("link", { name: "주문" })).toHaveCount(0);

  await page.getByLabel("품절 제외").click();
  await expect(page).toHaveURL(/[?&]inStockOnly=true/);
  await expect(keyboard()).toBeVisible();
  await expect(arm()).toHaveCount(0);
  await expect(page.getByLabel("품절 제외")).toBeChecked();
});
