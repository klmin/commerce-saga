import { expect, type Page } from "@playwright/test";

// 개발용 시드 사용자 (auth-service db/dev-seed, README). 로컬 개발용 값이다
export const DEV_PASSWORD = process.env.E2E_DEV_PASSWORD ?? "local-dev-pass";

/** product-service 시드 상품의 고정 id (UUID, ADR 0018). 서비스 사이 시드와 같다 */
export const SEED_PRODUCT = {
  /** 무선 키보드 */
  keyboard: "01900000-0000-7000-8000-000000000001",
  /** 무선 마우스 */
  mouse: "01900000-0000-7000-8000-000000000002",
  /** USB-C 허브 */
  hub: "01900000-0000-7000-8000-000000000003",
  /** 한정판 키캡 (재고 1) */
  keycap: "01900000-0000-7000-8000-000000000004",
  /** 단종 모니터암 (재고 0) */
  monitorArm: "01900000-0000-7000-8000-000000000005",
} as const;

/** 상품 화면은 로그인하지 않아도 보인다. 헤더의 로그인 버튼으로 Gateway 로그인 → SAS 로그인 화면(/signin)으로 간다 */
export async function openSignIn(page: Page) {
  await page.getByRole("banner").getByRole("button", { name: "로그인 / 회원가입" }).click();
  await expect(page).toHaveURL(/\/signin/);
}

/**
 * 홈은 로그인 버튼으로, 로그인이 필요한 화면은 열면 세션이 없어 바로 Gateway 로그인 → SAS 로그인 화면(/signin, 인증 화면 SPA)으로 간다 (ADR 0017).
 * 로그인하면 돌아가려던 화면으로 돌아온다
 */
export async function login(page: Page, path = "/", loginId = "user1", password = DEV_PASSWORD) {
  await page.goto(path);
  if (path === "/") {
    await openSignIn(page);
  }
  await expect(page).toHaveURL(/\/signin/);
  await page.getByLabel("아이디").fill(loginId);
  await page.getByLabel("비밀번호", { exact: true }).fill(password);
  await page.getByRole("button", { name: "로그인" }).click();
  await expectSignedIn(page);
}

/** 헤더에 로그아웃 버튼과 닉네임이 보인다. 닉네임은 무작위라 모양만 본다 (형용사·동물·숫자 4자리, ADR 0044). 시드 사용자는 DB 기본값이라 띄어 쓴다 */
export async function expectSignedIn(page: Page) {
  const header = page.getByRole("banner");
  await expect(header.getByRole("button", { name: "로그아웃" })).toBeVisible();
  await expect(header.getByText(/^[가-힣]+ ?[가-힣]+ ?\d{4}님$/)).toBeVisible();
}

const MAILPIT_URL = process.env.E2E_MAILPIT_URL ?? "http://localhost:8025";

/**
 * 새 사용자로 가입하고 로그인된 채 홈으로 돌아온다. 가입 축하 포인트 계정이 생길 때까지 기다린다 (시나리오 13).
 * 다른 시나리오의 기록·잔액과 섞이지 않게 새 사용자로 돈다. 인증 코드는 개발용 메일함(Mailpit)에서 읽는다 (ADR 0044).
 * 한 번 돌 때 가입이 20번을 넘어, auth-service 를 AUTH_EMAIL_MAX_SENDS_PER_CLIENT 를 올려 띄운다(browser-e2e.yml)
 */
export async function signUpFresh(page: Page): Promise<string> {
  const loginId = `e2e_${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;
  const email = `${loginId}@example.com`;
  await page.goto("/");
  await openSignIn(page);
  await page.getByRole("link", { name: "회원가입" }).click();
  // 로그인·가입 화면 모두 "아이디" 칸이 있어, 가입 화면으로 바뀌기 전에 입력하면 로그인 화면 칸에 들어간다
  await expect(page.getByRole("heading", { name: "회원가입" })).toBeVisible();
  await page.getByLabel("아이디").fill(loginId);
  await page.getByLabel("비밀번호", { exact: true }).fill("e2e-password");
  await page.getByLabel("이메일").fill(email);
  await page.getByRole("button", { name: "코드 받기" }).click();
  await expect(page.getByRole("status")).toContainText("코드를 보냈습니다");
  await page.getByLabel("인증 코드").fill(await mailCode(page, email));
  await page.getByRole("button", { name: "가입하고 로그인" }).click();
  await expectSignedIn(page);
  await expect(async () => {
    await page.goto("/points");
    await expect(page.getByText("1,000P", { exact: true })).toBeVisible({ timeout: 1_000 });
  }).toPass({ timeout: 20_000 });
  await page.goto("/");
  return loginId;
}

async function mailCode(page: Page, email: string): Promise<string> {
  const res = await page.request.get(`${MAILPIT_URL}/api/v1/search`, {
    params: { query: `to:${email}`, limit: 1 },
  });
  const { messages } = (await res.json()) as { messages: { Subject: string }[] };
  return messages[0].Subject.replace(/\D/g, "");
}

/**
 * 주문 상세에서 결제 대기(ADR 0043)가 되면 "테스트 결제"를 누른다. 낼 돈이 있는 주문은 사용자가 결제해야 결제로 넘어간다.
 * 결제가 접수되면 결제 칸이 사라진다
 */
export async function payWithTestPayment(page: Page) {
  const panel = page.getByRole("region", { name: "결제하기" });
  await expect(page.getByTestId("saga-state")).toHaveText("결제 대기", { timeout: 20_000 });
  await panel.getByRole("button", { name: "테스트 결제" }).click();
  await expect(panel).toHaveCount(0, { timeout: 20_000 });
}
