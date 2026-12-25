import { expect, test } from "@playwright/test";

import { SEED_PRODUCT, signUpFresh } from "./helpers";

// 찜 (ADR 0050)
test("하트를 누르면 찜한 상품에 모이고, 다시 누르면 지워진다", async ({ page }) => {
  await signUpFresh(page);
  await page.goto(`/products/${SEED_PRODUCT.mouse}`);
  const heart = page.getByRole("button", { name: "무선 마우스 찜" });
  await expect(heart).toHaveAttribute("aria-pressed", "false");
  const saved = page.waitForResponse((res) => res.url().includes("/api/wishes/"));
  await heart.click();
  expect((await saved).status()).toBe(204);
  await page.reload();
  await expect(heart).toHaveAttribute("aria-pressed", "true");

  await page.getByRole("button", { name: "내 정보" }).click();
  await page.getByRole("menuitem", { name: "찜한 상품" }).click();
  await expect(page).toHaveURL(/\/wishes$/);
  await expect(page.getByRole("link", { name: "무선 마우스" })).toBeVisible();

  const removed = page.waitForResponse((res) => res.url().includes("/api/wishes/"));
  await heart.click();
  expect((await removed).status()).toBe(204);
  await page.reload();
  await expect(page.getByText("찜한 상품이 없습니다")).toBeVisible();
});
