import { expect, test } from "@playwright/test";

import { SEED_PRODUCT } from "./helpers";

// 최근 본 상품 (ADR 0055)
test("로그인하지 않아도 본 상품이 최근 것부터 홈과 상세에 보이고, 모두 지울 수 있다", async ({
  page,
}) => {
  const recent = page.getByRole("list", { name: "최근 본 상품" });
  for (const [id, name] of [
    [SEED_PRODUCT.mouse, "무선 마우스"],
    [SEED_PRODUCT.hub, "USB-C 허브"],
  ]) {
    await page.goto(`/products/${id}`);
    await expect(page.getByRole("heading", { level: 1, name })).toBeVisible();
  }
  // 상세에서는 지금 보는 상품을 뺀다
  await expect(recent.getByRole("link")).toHaveText([/무선 마우스/]);

  await page.goto("/");
  await expect(recent.getByRole("link")).toHaveText([/USB-C 허브/, /무선 마우스/]);
  await page.getByRole("button", { name: "모두 지우기" }).click();
  await expect(recent).toHaveCount(0);
  await page.reload();
  await expect(page.getByRole("list", { name: "상품 목록" })).toBeVisible();
  await expect(recent).toHaveCount(0);
});
