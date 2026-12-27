import { expect, test } from "@playwright/test";

import { payWithTestPayment, SEED_PRODUCT, signUpFresh } from "./helpers";

// 별점·리뷰 (ADR 0051). 산 회원만 쓴다
test("사기 전에는 평가할 수 없고, 사면 주문 화면에서 리뷰를 쓰고 고치고 지운다", async ({
  page,
  browser,
}) => {
  await signUpFresh(page);
  await page.goto(`/products/${SEED_PRODUCT.hub}`);
  const reviews = page.getByRole("region", { name: "평점과 리뷰" });
  await expect(reviews.getByText("이 상품을 산 회원만 평가할 수 있습니다.")).toBeVisible();

  await page.goto(`/orders/new?productId=${SEED_PRODUCT.hub}`);
  await page.getByRole("button", { name: "주문하기" }).click();
  await payWithTestPayment(page);
  await expect(page.getByTestId("saga-state")).toHaveText("완료", { timeout: 20_000 });
  await page.getByRole("link", { name: /리뷰 쓰기$/ }).click();
  await expect(page).toHaveURL(new RegExp(`/products/${SEED_PRODUCT.hub}#reviews$`));

  // 다른 실행이 남긴 리뷰와 섞이지 않게 글로 찾는다
  const text = `튼튼해요 ${Date.now()}`;
  const mine = reviews.getByRole("list", { name: "리뷰" }).getByRole("listitem");
  await reviews.getByRole("radio", { name: "5점" }).check({ force: true });
  await reviews.getByLabel("리뷰 (선택)").fill(text);
  await reviews.getByRole("button", { name: "등록" }).click();
  await expect(mine.filter({ hasText: text })).toContainText(/[가-힣]+ ?\d{4}/);

  await reviews.getByRole("button", { name: "내 리뷰 고치기" }).click();
  await reviews.getByLabel("리뷰 (선택)").fill(`${text} 다시`);
  await reviews.getByRole("button", { name: "고치기", exact: true }).click();
  await expect(mine.filter({ hasText: `${text} 다시` })).toContainText("(고침)");

  // 평점은 이벤트로 검색에 들어가 몇 초 뒤 정렬에 반영된다 (ADR 0054).
  // 예시 리뷰(order V20)로는 머그컵 세트가 5점 둘, 허브가 4·5점이다. 허브가 5점을 하나 더 받으면 리뷰는 더 많고 별점은 더 낮다
  for (const [sort, hubFirst] of [
    ["rating", false],
    ["reviews", true],
  ] as const) {
    await expect(async () => {
      await page.goto(`/?sort=${sort}`);
      const cards = page.getByRole("list", { name: "상품 목록" }).getByRole("listitem");
      await expect(cards.first()).toBeVisible({ timeout: 2_000 });
      const names = await cards.allInnerTexts();
      const hub = names.findIndex((name) => name.includes("허브"));
      const mug = names.findIndex((name) => name.includes("머그컵"));
      expect(hub).toBeGreaterThanOrEqual(0);
      expect(mug).toBeGreaterThanOrEqual(0);
      expect(hub < mug).toBe(hubFirst);
    }).toPass({ timeout: 30_000 });
  }
  await page.goto(`/products/${SEED_PRODUCT.hub}`);

  // 다른 회원이 도움돼요를 누르고 취소한다 (ADR 0052). 내 리뷰에는 버튼이 없다
  await expect(mine.filter({ hasText: text }).getByRole("button")).toHaveCount(0);
  const other = await browser.newContext();
  const visitor = await other.newPage();
  await signUpFresh(visitor);
  await visitor.goto(`/products/${SEED_PRODUCT.hub}`);
  const theirs = visitor
    .getByRole("list", { name: "리뷰" })
    .getByRole("listitem")
    .filter({ hasText: text });
  await theirs.getByRole("button", { name: "도움돼요" }).click();
  await expect(theirs.getByRole("button", { name: "도움돼요 1", pressed: true })).toBeVisible();
  await visitor.reload();
  await theirs.getByRole("button", { name: "도움돼요 1", pressed: true }).click();
  await expect(theirs.getByRole("button", { name: "도움돼요", exact: true })).toBeVisible();
  await other.close();

  // 목록 카드에도 평점이 보인다
  await page.goto("/?q=허브");
  await expect(
    page.getByRole("list", { name: "상품 목록" }).getByRole("listitem").first(),
  ).toContainText("★");

  await page.goto(`/products/${SEED_PRODUCT.hub}`);
  await reviews.getByRole("button", { name: "내 리뷰 고치기" }).click();
  await reviews.getByRole("button", { name: "리뷰 삭제" }).click();
  await expect(reviews.getByRole("button", { name: "리뷰 쓰기" })).toBeVisible();
  await expect(mine.filter({ hasText: text })).toHaveCount(0);
});
