import { devices, expect, test } from "@playwright/test";

import { login, WEB_URL } from "./helpers";

// 하루 방문자 수 (ADR 0048): 로그인하지 않은 방문도 관리자 통계의 오늘 방문자에 들어간다
test("쇼핑몰을 열면 관리자 통계의 오늘 방문자에 세어진다", async ({ page, browser }) => {
  const context = await browser.newContext({
    baseURL: WEB_URL,
    // Gateway 는 HeadlessChrome 을 로봇으로 보고 세지 않는다
    userAgent: devices["Desktop Chrome"].userAgent,
  });
  const guest = await context.newPage();
  const recorded = guest.waitForResponse((res) => new URL(res.url()).pathname === "/api/visits");
  await guest.goto("/");
  expect((await recorded).status()).toBe(204);
  const first = (await context.cookies(`${WEB_URL}/api/visits`)).find((c) => c.name === "VISIT_ID");
  expect(first?.httpOnly).toBe(true);

  // 다시 열어도 같은 방문자다
  const again = guest.waitForResponse((res) => new URL(res.url()).pathname === "/api/visits");
  await guest.reload();
  expect((await again).status()).toBe(204);
  const second = (await context.cookies(`${WEB_URL}/api/visits`)).find(
    (c) => c.name === "VISIT_ID",
  );
  expect(second?.value).toBe(first?.value);
  await context.close();

  await login(page, "admin", "/stats");
  await expect(page.getByTestId("visitors-today")).toHaveText(/^[1-9][\d,]*명$/);
});
