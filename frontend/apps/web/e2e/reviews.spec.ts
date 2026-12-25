import { expect, test } from "@playwright/test";

import { payWithTestPayment, SEED_PRODUCT, signUpFresh } from "./helpers";

// 별점·리뷰 (ADR 0051). 산 회원만 쓴다
test("사기 전에는 평가할 수 없고, 사면 주문 화면에서 리뷰를 쓰고 고치고 지운다", async ({
  page,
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
  await reviews.getByRole("radio", { name: "4점" }).check({ force: true });
  await reviews.getByLabel("리뷰 (선택)").fill(text);
  await reviews.getByRole("button", { name: "등록" }).click();
  await expect(mine.filter({ hasText: text })).toContainText(/[가-힣]+ ?\d{4}/);

  await reviews.getByRole("button", { name: "내 리뷰 고치기" }).click();
  await reviews.getByLabel("리뷰 (선택)").fill(`${text} 다시`);
  await reviews.getByRole("button", { name: "고치기", exact: true }).click();
  await expect(mine.filter({ hasText: `${text} 다시` })).toContainText("(고침)");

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
