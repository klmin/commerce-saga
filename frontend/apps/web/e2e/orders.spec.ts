import { expect, test } from "@playwright/test";

import { login, payWithTestPayment, SEED_PRODUCT, signUpFresh } from "./helpers";

// 주문 Saga 전체(order·inventory·point·payment + Kafka)가 떠 있어야 한다. 가입한 새 사용자로 돌아 시드 잔액에 기대지 않는다

test("포인트를 써서 주문하면 Saga 가 재고 → 포인트 → 결제 대기 → (테스트 결제) → 결제 → 완료로 진행된다", async ({
  page,
}) => {
  await signUpFresh(page);
  await page.goto(`/orders/new?productId=${SEED_PRODUCT.mouse}`);
  await page.getByLabel("사용할 포인트").fill("300");
  await expect(page.getByText("24,700원")).toBeVisible();
  await page.getByRole("button", { name: "주문하기" }).click();

  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  // 재고·포인트를 잡은 뒤 결제를 기다린다 (ADR 0043). 결제 칸에 낼 금액이 보인다
  const panel = page.getByRole("region", { name: "결제하기" });
  await expect(page.getByTestId("saga-state")).toHaveText("결제 대기", { timeout: 20_000 });
  await expect(panel).toContainText("24,700원");
  await expect(panel).toContainText("실제로 돈이 나가지 않습니다");
  await expect(
    page.getByRole("list", { name: "주문 처리 단계" }).getByRole("listitem").nth(2),
  ).toContainText("결제 기다리는 중");
  await panel.getByRole("button", { name: "테스트 결제" }).click();
  // 결제가 접수되면 결제 칸이 사라지고, 진행 중이면 화면이 스스로 갱신된다
  await expect(panel).toHaveCount(0, { timeout: 20_000 });
  await expect(page.getByTestId("saga-state")).toHaveText("완료", { timeout: 20_000 });
  const steps = page.getByRole("list", { name: "주문 처리 단계" }).getByRole("listitem");
  await expect(steps).toHaveCount(4);
  for (const step of await steps.all()) {
    await expect(step).toHaveAttribute("data-status", "done");
  }
  await expect(
    page.getByRole("list", { name: "주문 처리 기록" }).getByText("포인트 차감됨", { exact: true }),
  ).toBeVisible();
  await expect(
    page.getByRole("list", { name: "주문 처리 기록" }).getByText("결제 요청", { exact: true }),
  ).toBeVisible();

  await page.goto("/points");
  await expect(page.getByText("700P", { exact: true })).toBeVisible();
});

// 주문 취소 (ADR 0020·0024): 완료된 주문을 취소하면 남은 줄 전부의 취소 건으로 결제 환불 → 포인트 환불 → 재고 반환
test("완료된 주문을 취소하면 결제·포인트가 환불되고 재고가 반환된다", async ({ page }) => {
  await signUpFresh(page);
  await page.goto(`/orders/new?productId=${SEED_PRODUCT.mouse}`);
  await page.getByLabel("사용할 포인트").fill("300");
  await page.getByRole("button", { name: "주문하기" }).click();
  await payWithTestPayment(page);
  await expect(page.getByTestId("saga-state")).toHaveText("완료", { timeout: 20_000 });

  await page.getByRole("button", { name: "주문 취소" }).click();
  await expect(page.getByText("결제 금액과 포인트를 환불하고 주문을 취소할까요?")).toBeVisible();
  await page.getByRole("button", { name: "취소하기" }).click();

  await expect(page.getByTestId("saga-state")).toHaveText("취소", { timeout: 30_000 });
  await expect(page.getByText("취소 사유: 사용자 취소")).toBeVisible();
  await expect(page.getByRole("button", { name: "주문 취소" })).toHaveCount(0);
  const steps = page.getByRole("list", { name: "주문 처리 단계" }).getByRole("listitem");
  await expect(steps.nth(0)).toHaveAttribute("data-status", "undone");
  await expect(steps.nth(0)).toContainText("재고 반환");
  await expect(steps.nth(1)).toContainText("포인트 환불");
  // 완료 후 취소는 남은 줄 전부의 취소 건으로 결제 환불 → 포인트 환불 → 재고 반환 (ADR 0024)
  await expect(steps.nth(2)).toContainText("결제 환불");
  await expect(
    page.getByRole("list", { name: "주문 처리 기록" }).getByText("재고 반환됨", { exact: true }),
  ).toBeVisible();

  // 포인트가 가입 축하 1,000P 그대로
  await page.goto("/points");
  await expect(page.getByText("1,000P", { exact: true })).toBeVisible();
});

// 결제 대기 중 취소 (ADR 0043·0020): 기다릴 응답이 없어 바로 포인트 환불 → 재고 해제. 결제는 하지 않았다
test("결제하기 전에 주문을 취소하면 잡아 둔 포인트·재고를 되돌리고 결제 칸이 사라진다", async ({
  page,
}) => {
  await signUpFresh(page);
  await page.goto(`/orders/new?productId=${SEED_PRODUCT.mouse}`);
  await page.getByLabel("사용할 포인트").fill("300");
  await page.getByRole("button", { name: "주문하기" }).click();
  const panel = page.getByRole("region", { name: "결제하기" });
  await expect(page.getByTestId("saga-state")).toHaveText("결제 대기", { timeout: 20_000 });
  await expect(panel).toBeVisible();

  await page.getByRole("button", { name: "결제하지 않고 취소" }).click();
  await expect(page.getByText("결제 전인 주문을 취소할까요?")).toBeVisible();
  await page.getByRole("button", { name: "취소하기" }).click();
  await expect(panel).toHaveCount(0);

  await expect(page.getByTestId("saga-state")).toHaveText("취소", { timeout: 30_000 });
  await expect(page.getByText("취소 사유: 사용자 취소")).toBeVisible();
  const steps = page.getByRole("list", { name: "주문 처리 단계" }).getByRole("listitem");
  await expect(steps.nth(1)).toContainText("포인트 환불");
  await expect(steps.nth(2)).toContainText("진행 안 함");
  await page.goto("/payments");
  await expect(page.getByText("아직 결제가 없습니다.")).toBeVisible();
  await page.goto("/points");
  await expect(page.getByText("1,000P", { exact: true })).toBeVisible();
});

// 품절 상품은 주문 폼에서 수량을 넣을 수 없다 (ADR 0025). 화면을 거치지 않은 품절 주문은 서버가 주문 전에 409 로 거절하고
// (smoke-saga 2, 주문 서비스 테스트), 확인과 예약 사이 경쟁으로 예약이 실패하는 Saga 보상은 smoke-saga 2b 가 본다
test("품절 상품은 주문 폼에서 수량을 넣을 수 없고 주문되지 않는다", async ({ page }) => {
  await signUpFresh(page);
  await page.goto(`/orders/new?productId=${SEED_PRODUCT.monitorArm}`);

  const quantity = page.getByLabel("단종 모니터암 수량");
  await expect(quantity).toBeDisabled();
  await expect(quantity).toHaveValue("0");
  await expect(page.getByText("· 품절")).toBeVisible();

  await page.getByRole("button", { name: "주문하기" }).click();
  await expect(page.getByRole("alert")).toContainText("주문할 상품의 수량을 입력해 주세요.");
  await expect(page).toHaveURL(/\/orders\/new/);
});

test("포인트가 모자라면 포인트 단계에서 실패하고 재고를 되돌린다 (보상)", async ({ page }) => {
  await signUpFresh(page);
  await page.goto(`/orders/new?productId=${SEED_PRODUCT.keyboard}`);
  await page.getByLabel("사용할 포인트").fill("5000");
  await page.getByRole("button", { name: "주문하기" }).click();

  await expect(page.getByTestId("saga-state")).toHaveText("취소", { timeout: 20_000 });
  const stock = page.getByRole("list", { name: "주문 처리 단계" }).getByRole("listitem").first();
  await expect(stock).toHaveAttribute("data-status", "undone");
  await expect(
    page.getByRole("list", { name: "주문 처리 기록" }).getByText("재고 해제됨", { exact: true }),
  ).toBeVisible();
  await page.goto("/points");
  await expect(page.getByText("1,000P", { exact: true })).toBeVisible();
});

test("주문 버튼을 여러 번 눌러도 주문은 한 건이다 (Idempotency-Key, 시나리오 10)", async ({
  page,
}) => {
  await signUpFresh(page);
  await page.goto(`/orders/new?productId=${SEED_PRODUCT.hub}`);
  const submit = page.getByRole("button", { name: "주문하기" });
  // 주문 폼이 그려질 때까지 기다린다(재고를 읽는 동안은 자리 표시만 있다). 헤더의 로그아웃 폼과 헷갈리지 않게
  // 주문하기 버튼이 든 폼을 고른다. 응답 전에 연달아 제출한다 (버튼이 잠기기 전에 같은 폼을 세 번 보낸다)
  await expect(submit).toBeVisible();
  await page.locator("form", { has: submit }).evaluate((form: HTMLFormElement) => {
    form.requestSubmit();
    form.requestSubmit();
    form.requestSubmit();
  });
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/, { timeout: 15_000 });
  await expect(submit).toHaveCount(0);

  await page.goto("/orders");
  await expect(page.getByRole("link", { name: /USB-C 허브/ })).toHaveCount(1);
});

test("남의 주문은 볼 수 없다 (소유권, 없는 주문과 같은 화면)", async ({ page, browser }) => {
  await signUpFresh(page);
  await page.goto(`/orders/new?productId=${SEED_PRODUCT.keyboard}`);
  await page.getByRole("button", { name: "주문하기" }).click();
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  const mine = page.url();

  // 다른 브라우저(쿠키가 따로)에서 다른 사용자로
  const other = await browser.newPage({ baseURL: test.info().project.use.baseURL });
  await login(other, "/orders", "user2");

  await other.goto(mine);
  await expect(other.getByRole("heading", { name: "페이지를 찾을 수 없습니다" })).toBeVisible();
  await other.goto("/orders/01a20000-0000-7000-8000-000000000000");
  await expect(other.getByRole("heading", { name: "페이지를 찾을 수 없습니다" })).toBeVisible();
  await other.close();
});

test("장바구니에 담아 주문하면 주문한 상품이 장바구니에서 빠진다 (후속 4-1c)", async ({ page }) => {
  await signUpFresh(page);
  await page.getByRole("button", { name: "무선 마우스 장바구니 담기" }).click();
  await expect(page).toHaveURL(/\/cart$/);
  const items = page.getByRole("list", { name: "장바구니 상품" }).getByRole("listitem");
  await expect(items).toHaveCount(1);
  await expect(items.first()).toContainText("무선 마우스");
  await expect(page.getByTestId("cart-total")).toHaveText("25,000원");

  // 고르지 않은 상품은 주문서에 나오지 않고 장바구니에 남는다. 수량은 − · + 로 바로 바뀐다
  await page.goto("/");
  await page.getByRole("button", { name: "무선 키보드 장바구니 담기" }).click();
  await expect(items).toHaveCount(2);
  await page.getByLabel("무선 키보드 선택").uncheck();
  await page.getByRole("button", { name: "무선 마우스 하나 늘리기" }).click();
  await expect(page.getByTestId("cart-total")).toHaveText("50,000원");
  await page.getByRole("button", { name: "선택한 상품 1개 주문하기" }).click();
  await expect(page).toHaveURL(/\/orders\/new[?]cart=/);
  await expect(page.getByLabel("무선 마우스 수량")).toHaveValue("2");
  await expect(page.getByRole("list", { name: "주문 상품" }).getByRole("listitem")).toHaveCount(1);

  await page.getByRole("button", { name: "주문하기", exact: true }).click();
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  await payWithTestPayment(page);
  await expect(page.getByTestId("saga-state")).toHaveText("완료", { timeout: 20_000 });

  await page.goto("/cart");
  await expect(items).toHaveCount(1);
  await expect(items.first()).toContainText("무선 키보드");
  await page.getByRole("button", { name: "무선 키보드 삭제" }).click();
  await expect(page.getByText("장바구니가 비어 있습니다.")).toBeVisible();
});

// 완료된 주문의 상품별 취소·반품 (ADR 0024): 하나만 돌려받으면 주문은 완료 그대로, 나머지까지 취소하면 주문 취소
test("완료된 주문에서 상품 하나만 취소·반품하고, 나머지는 주문 취소로 돌려받는다", async ({
  page,
}) => {
  await signUpFresh(page);
  await page.getByRole("button", { name: "무선 키보드 장바구니 담기" }).click();
  await expect(page).toHaveURL(/\/cart$/);
  await page.goto("/");
  await page.getByRole("button", { name: "무선 마우스 장바구니 담기" }).click();
  await expect(page).toHaveURL(/\/cart$/);
  await expect(page.getByRole("list", { name: "장바구니 상품" }).getByRole("listitem")).toHaveCount(
    2,
  );
  await page.getByRole("button", { name: "선택한 상품 2개 주문하기" }).click();
  await page.getByRole("button", { name: "주문하기", exact: true }).click();
  await expect(page).toHaveURL(/\/orders\/[0-9a-f-]{36}$/);
  await payWithTestPayment(page);
  await expect(page.getByTestId("saga-state")).toHaveText("완료", { timeout: 20_000 });
  await expect(page.getByTestId("returnable-until")).toContainText("까지");

  // 마우스만 골라 취소·반품: 현금 25,000원을 돌려받는다
  const picker = page.getByRole("group", { name: "상품 골라 취소·반품" });
  await picker.getByLabel(/무선 마우스/).check();
  await picker.getByRole("button", { name: "선택 상품 취소·반품" }).click();
  await expect(picker.getByText(/현금 25,000원/)).toBeVisible();
  await picker.getByRole("button", { name: "취소·반품하기" }).click();

  const history = page.getByRole("region", { name: "취소·반품 내역" });
  // 환불이 끝날 때까지 처리 중 안내가 보인다
  await expect(history.getByRole("listitem")).toHaveCount(1, { timeout: 30_000 });
  await expect(history.getByRole("listitem").first()).toContainText("무선 마우스");
  await expect(history.getByRole("listitem").first()).toContainText("환불 25,000원");
  await expect(history.getByRole("listitem").first()).toContainText("환불 완료", {
    timeout: 30_000,
  });
  // 주문은 완료 그대로, 마우스 줄만 취소·반품으로 표시
  await expect(page.getByTestId("saga-state")).toHaveText("완료");
  await expect(page.locator("li[data-cancelled]")).toContainText("무선 마우스");
  // 남은 상품이 하나라 고르는 칸은 없고, 주문 취소가 남은 상품 전부를 돌려받는다
  await expect(picker).toHaveCount(0);

  await page.getByRole("button", { name: "주문 취소" }).click();
  await expect(
    page.getByText("남은 상품의 결제 금액과 포인트를 환불하고 주문을 취소할까요?"),
  ).toBeVisible();
  await page.getByRole("button", { name: "취소하기" }).click();
  await expect(page.getByTestId("saga-state")).toHaveText("취소", { timeout: 30_000 });
  await expect(history.getByRole("listitem")).toHaveCount(2);
  await expect(history.getByRole("listitem").nth(1)).toContainText("환불 39,000원");
  await expect(history.getByRole("listitem").nth(1)).toContainText("환불 완료", {
    timeout: 30_000,
  });
  await expect(page.getByRole("button", { name: "주문 취소" })).toHaveCount(0);
});
