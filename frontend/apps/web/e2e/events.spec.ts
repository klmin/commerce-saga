import { expect, test } from "@playwright/test";

import { signUpFresh } from "./helpers";

// 이벤트 (ADR 0058): 로그인하지 않아도 보고, 회원은 받은 쿠폰을 쿠폰함에서 본다
test("이벤트는 로그인 없이 보이고, 회원이 받은 쿠폰은 쿠폰함에 들어간다", async ({ page }) => {
  await page.goto("/events");
  await expect(page.getByRole("heading", { name: "선착순 100명 쿠폰" })).toBeVisible();
  await expect(page.getByRole("button", { name: "가입하고 혜택 받기" })).toBeVisible();

  await signUpFresh(page);
  await page.getByRole("banner").getByRole("link", { name: "이벤트" }).click();
  await expect(page).toHaveURL(/\/events$/);
  const claim = page.getByRole("button", { name: "전 회원 감사 쿠폰 받기" });
  await claim.click();
  await expect(claim).toHaveText("받음");

  const toast = page.getByRole("region", { name: /^알림/ });
  await expect(toast).toContainText("전 회원 감사 쿠폰을 받았습니다");
  await toast.getByRole("link", { name: "쿠폰함 보기" }).click();
  await expect(toast).not.toContainText("쿠폰을 받았습니다");
  await expect(
    page
      .getByRole("list", { name: "내 쿠폰" })
      .getByRole("listitem")
      .filter({ hasText: "전 회원 감사 쿠폰" }),
  ).toContainText("사용 가능");
});
