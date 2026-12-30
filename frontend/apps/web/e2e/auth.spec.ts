import { expect, test } from "@playwright/test";

import { DEV_PASSWORD, expectSignedIn, login, openSignIn, signUpFresh } from "./helpers";

test("로그인하지 않으면 SAS 로그인 화면으로, 로그인하면 가려던 화면으로 돌아온다", async ({
  page,
}) => {
  await page.goto("/points");
  await expect(page).toHaveURL(/\/signin/);

  await page.getByLabel("아이디").fill("user1");
  await page.getByLabel("비밀번호", { exact: true }).fill("not-the-password");
  await page.getByRole("button", { name: "로그인" }).click();
  await expect(page).toHaveURL(/\/signin\?error/);
  await expect(page.getByText("아이디 또는 비밀번호가 맞지 않습니다.")).toBeVisible();

  await page.getByLabel("아이디").fill("user1");
  await page.getByLabel("비밀번호", { exact: true }).fill(DEV_PASSWORD);
  await page.getByRole("button", { name: "로그인" }).click();
  await expect(page).toHaveURL(/:5173\/points$|\/points$/);
  await expect(page.getByText("포인트 내역")).toBeVisible();

  // 세션 쿠키(GW_SESSION)는 httpOnly 라 페이지 JS 가 볼 수 없다. 보이는 것은 CSRF 토큰뿐이다
  const cookies = await page.evaluate(() => document.cookie);
  expect(cookies).not.toContain("GW_SESSION");
  expect(cookies).not.toContain("AUTH_SESSION");
});

test("인증 화면에 바로 오면 로그인 안 했으면 로그인 화면, 했으면 로그인 창 없이 사용자 화면으로", async ({
  page,
}) => {
  await page.goto("/orders");
  await expect(page).toHaveURL(/\/signin/);
  // 인증 화면의 첫 주소 (호스트 방식 http://auth…/, 경로 방식 …/auth/)
  const authHome = page.url().replace(/signin.*$/, "");

  // 위에서 시작한 로그인(저장된 인가 요청)을 지워 주소로 바로 온 브라우저로 만든다
  await page.context().clearCookies();
  await page.goto(authHome);
  await expect(page).toHaveURL(/\/signin$/);
  await page.getByLabel("아이디").fill("user1");
  await page.getByLabel("비밀번호", { exact: true }).fill(DEV_PASSWORD);
  await page.getByRole("button", { name: "로그인" }).click();
  await expectSignedIn(page);

  // 이미 로그인했으면 인증 화면의 첫 주소·로그인 화면 모두 로그인 창 대신 사용자 화면으로 (auth-service GET login)
  for (const url of [authHome, `${authHome}signin`]) {
    await page.goto(url);
    await expectSignedIn(page);
    await expect(page).not.toHaveURL(/\/signin/);
  }
});

test("로그아웃하면 홈으로 돌아오고, SSO 세션까지 끝나 로그인하려면 다시 로그인 화면이 나온다", async ({
  page,
}) => {
  await login(page);
  await page.getByRole("button", { name: "로그아웃" }).click();
  // Gateway 세션 삭제 → SAS OIDC 로그아웃 → 화면 홈(로그인하지 않은 채) → 로그인을 눌러도 SAS 세션이 없어 로그인 화면
  await openSignIn(page);
  await expect(page.getByLabel("아이디")).toBeVisible();
});

test("가입하면 바로 로그인되고 가입 축하 포인트 1,000P 가 생긴다 (auth.events → point-service)", async ({
  page,
}) => {
  // 가입 화면(이메일 코드 인증) → 바로 로그인 → 이벤트로 몇 초 안에 포인트 계정
  await signUpFresh(page);
});

test("가입이 거절되면 그 칸에 이유를 보이고 입력은 모두 남는다", async ({ page }) => {
  await page.goto("/");
  await openSignIn(page);
  await page.getByRole("link", { name: "회원가입" }).click();
  await expect(page.getByRole("heading", { name: "회원가입" })).toBeVisible();
  const loginId = page.getByLabel("아이디");
  await loginId.fill("User1");
  await expect(loginId).toHaveAccessibleDescription(/만 쓸 수 있습니다/);

  await loginId.fill("user1");
  await page.getByLabel("비밀번호", { exact: true }).fill("e2e-password");
  await page.getByLabel("이메일").fill("e2e-rejected@example.com");
  await page.getByLabel("인증 코드").fill("123456");
  await page.getByRole("button", { name: "가입하고 로그인" }).click();
  await expect(loginId).toHaveAccessibleDescription("이미 사용 중인 아이디입니다.");
  await expect(page.getByLabel("비밀번호", { exact: true })).toHaveValue("e2e-password");
  await expect(page.getByLabel("이메일")).toHaveValue("e2e-rejected@example.com");
  await expect(page.getByLabel("인증 코드")).toHaveValue("123456");
});

test("로그인 기기: 다른 브라우저를 로그아웃하면 그 브라우저의 SSO 세션과 Gateway 세션이 바로 끝난다 (후속 5-6, ADR 0034)", async ({
  page,
  browser,
}) => {
  // 다른 시나리오의 로그인과 섞이지 않게 새 사용자로
  const loginId = await signUpFresh(page);
  const other = await (await browser.newContext()).newPage();
  await login(other, "/", loginId, "e2e-password");
  // 로그아웃 전: 다른 브라우저는 자기 Gateway 세션으로 API 를 부른다
  expect((await other.request.get("/api/me")).status()).toBe(200);

  // 사용자 화면 헤더의 내 정보 메뉴 → 인증 화면의 기기 목록 (SSO 세션이 있어 로그인 화면 없이)
  await page.getByRole("button", { name: "내 정보" }).click();
  await page.getByRole("menuitem", { name: "로그인 기기" }).click();
  await expect(page).toHaveURL(/\/devices$/);
  const devices = page.getByRole("list", { name: "로그인 기기" });
  await expect(devices.getByRole("listitem")).toHaveCount(2);
  await expect(devices.getByText("이 기기")).toBeVisible();

  await page.getByRole("button", { name: "다른 기기 모두 로그아웃" }).click();
  await expect(devices.getByRole("listitem")).toHaveCount(1);

  // 로그아웃된 브라우저: access token 이 아직 남았어도 Gateway 세션이 바로 끝나 API 는 401 (Back-Channel Logout, ADR 0034)
  expect((await other.request.get("/api/me")).status()).toBe(401);
  // SSO 세션도 없어 기기 화면을 열면 로그인 화면으로
  await other.getByRole("button", { name: "내 정보" }).click();
  await other.getByRole("menuitem", { name: "로그인 기기" }).click();
  await expect(other).toHaveURL(/\/signin/);
});

test("내 계정: 헤더 메뉴로 열어 닉네임을 바꾸면 헤더에 바로 보인다 (ADR 0044)", async ({
  page,
}) => {
  const loginId = await signUpFresh(page);
  await page.getByRole("button", { name: "내 정보" }).click();
  await page.getByRole("menuitem", { name: "내 계정" }).click();
  await expect(page).toHaveURL(/\/my-account$/);
  await expect(page.getByRole("list", { name: "로그인 수단" })).toContainText(loginId);
  await expect(page.getByText(`${loginId}@example.com`)).toBeVisible();

  await page.getByLabel("화면에 보일 이름").fill(" 푸른고래 ");
  await page.getByRole("button", { name: "저장" }).click();
  await expect(page.getByRole("status")).toContainText("닉네임을 바꿨습니다");
  await expect(page.getByLabel("화면에 보일 이름")).toHaveValue("푸른고래");

  await page.goto("/");
  await expect(page.getByRole("banner").getByText("푸른고래님")).toBeVisible();
});
