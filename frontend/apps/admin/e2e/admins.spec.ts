import { expect, test } from "@playwright/test";

import { login } from "./helpers";

// 관리자 권한 주기와 빼기 (ADR 0067). 받은 사람은 관리자 화면을 쓰지만 남에게 줄 수는 없다
test("최고 관리자가 권한을 주면 관리자 화면이 열리고, 빼면 다시 닫힌다", async ({
  page,
  browser,
}) => {
  await login(page, "admin");
  await page.getByRole("link", { name: "관리자 권한" }).click();
  const members = page.getByRole("list", { name: "회원" });
  await expect(members.getByText(/최고 관리자/)).toBeVisible();
  await page.getByLabel("회원 찾기").fill("user4");
  await page.getByRole("button", { name: "찾기" }).click();

  const change = async (action: string) => {
    await page.getByRole("button", { name: `user4 ${action}` }).click();
    await page.getByRole("dialog").getByRole("button", { name: action }).click();
  };
  const openAsUser4 = async () => {
    const context = await browser.newContext({ baseURL: new URL(page.url()).origin });
    const other = await context.newPage();
    await login(other, "user4", "/admins");
    return { context, other };
  };

  await change("권한 주기");
  await expect(page.getByRole("button", { name: "user4 권한 빼기" })).toBeVisible();
  const granted = await openAsUser4();
  await expect(
    granted.other.getByRole("heading", { name: "페이지를 찾을 수 없습니다" }),
  ).toBeVisible();
  await expect(granted.other.getByRole("link", { name: "상품 관리" })).toBeVisible();
  await expect(granted.other.getByRole("link", { name: "관리자 권한" })).toHaveCount(0);
  await granted.context.close();

  await change("권한 빼기");
  await expect(page.getByRole("button", { name: "user4 권한 주기" })).toBeVisible();
  await expect(
    page.getByRole("list", { name: "바꾼 기록" }).getByRole("listitem").first(),
  ).toContainText("user4 관리자 권한을 뺌");
  const revoked = await openAsUser4();
  await expect(
    revoked.other.getByRole("heading", { name: "관리자만 볼 수 있는 화면입니다" }),
  ).toBeVisible();
  await revoked.context.close();
});
