import { expect, type Locator, test } from "@playwright/test";

import { login, WEB_URL } from "./helpers";

// 이벤트와 홈 배너 관리 (ADR 0059): 올리면 로그인하지 않은 쇼핑몰 화면에 나오고, 끄면 사라진다

/** 위의 게시물 목록이 늦게 그려지면 폼이 밀린다. 가려진 라디오 대신 보이는 글자를 눌러야 멈춘 뒤에 눌린다 */
async function choosePlacement(form: Locator, name: string) {
  await form.getByText(name, { exact: true }).click();
  await expect(form.getByRole("radio", { name })).toBeChecked();
}

test("관리자가 올린 배너가 홈에 보이고, 끄면 사라진다", async ({ page, browser }) => {
  await login(page, "admin");
  await page.getByRole("link", { name: "게시물" }).click();
  await expect(page).toHaveURL(/\/posts$/);

  const title = `e2e 배너 ${Date.now().toString(36)}`;
  const form = page.getByRole("form", { name: "게시물 올리기" });
  await choosePlacement(form, "홈 배너");
  await form.getByLabel("제목").fill(title);
  // 다른 사이트는 https 만 된다
  await form.getByLabel("누르면 갈 주소").fill("http://example.com");
  await form.getByRole("button", { name: "올리기" }).click();
  await expect(form.getByRole("alert")).toContainText("이 사이트의 경로");
  await form.getByLabel("누르면 갈 주소").fill("/events");
  await form.getByRole("button", { name: "올리기" }).click();
  await expect(form.getByRole("status")).toContainText(`"${title}" 게시물을 올렸습니다`);

  const context = await browser.newContext({ baseURL: WEB_URL });
  const guest = await context.newPage();
  await guest.goto("/");
  await guest.getByRole("list", { name: "배너" }).getByRole("link", { name: title }).click();
  await expect(guest).toHaveURL(/\/events$/);
  await expect(guest.getByRole("heading", { name: "선착순 100명 쿠폰" })).toBeVisible();

  await page.getByRole("button", { name: `${title} 끄기` }).click();
  await expect(page.getByRole("button", { name: `${title} 켜기` })).toBeVisible();
  await guest.goto("/");
  await expect(guest.getByRole("list", { name: "배너" })).toBeVisible();
  await expect(guest.getByRole("link", { name: title })).toHaveCount(0);
  await context.close();
});

test("관리자가 올린 공지가 홈과 공지사항에 보이고, 끄면 사라진다", async ({ page, browser }) => {
  await login(page, "admin");
  await page.getByRole("link", { name: "게시물" }).click();

  const title = `e2e 공지 ${Date.now().toString(36)}`;
  const form = page.getByRole("form", { name: "게시물 올리기" });
  await choosePlacement(form, "공지");
  await form.getByLabel("제목").fill(title);
  await form.getByLabel("설명").fill("내일 새벽 2시에 점검합니다.");
  await form.getByLabel("순서").fill("0");
  await form.getByRole("button", { name: "올리기" }).click();
  await expect(form.getByRole("status")).toContainText(`"${title}" 게시물을 올렸습니다`);

  const context = await browser.newContext({ baseURL: WEB_URL });
  const guest = await context.newPage();
  await guest.goto("/");
  await guest.getByRole("link", { name: `공지 ${title}` }).click();
  await expect(guest).toHaveURL(/\/notices#/);
  await expect(guest.getByText("내일 새벽 2시에 점검합니다.")).toBeVisible();

  await page.getByRole("button", { name: `${title} 끄기` }).click();
  await expect(page.getByRole("button", { name: `${title} 켜기` })).toBeVisible();
  await guest.reload();
  await expect(guest.getByRole("heading", { name: "공지사항" })).toBeVisible();
  await expect(guest.getByText(title)).toHaveCount(0);
  await context.close();
});
