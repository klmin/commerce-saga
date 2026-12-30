import { expect, type Page } from "@playwright/test";

// 개발용 시드 사용자·관리자 (auth-service db/dev-seed, README). 로컬 개발용 값이다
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

/** 사용자 화면 주소 (관리자가 바꾼 것이 사용자 쪽에 어떻게 보이는지 확인할 때) */
export const WEB_URL = process.env.E2E_WEB_URL ?? "http://localhost:5173";

/**
 * 화면을 열면 세션이 없어 Gateway 로그인(관리자 화면이라 gateway-admin) → SAS 로그인 화면(/signin)으로 간다.
 * 로그인하면 열려던 화면으로 돌아온다
 */
export async function login(page: Page, loginId: string, path = "/") {
  await page.goto(path);
  await expect(page).toHaveURL(/\/signin/);
  await page.getByLabel("아이디").fill(loginId);
  await page.getByLabel("비밀번호", { exact: true }).fill(DEV_PASSWORD);
  await page.getByRole("button", { name: "로그인" }).click();
  // 관리자면 헤더의 로그아웃, 아니면 안내 화면의 "다른 계정으로 로그인"
  await expect(
    page.getByRole("button", { name: /^(로그아웃|다른 계정으로 로그인)$/ }),
  ).toBeVisible();
}

/**
 * 사용자 화면의 주문 상세에서 결제 대기(ADR 0043)가 되면 "테스트 결제"를 누른다 (사용자 화면 e2e helpers 와 같다).
 * 결제가 접수되면 결제 칸이 사라진다
 */
export async function payWithTestPayment(user: Page) {
  const panel = user.getByRole("region", { name: "결제하기" });
  await expect(user.getByTestId("saga-state")).toHaveText("결제 대기", { timeout: 20_000 });
  await panel.getByRole("button", { name: "테스트 결제" }).click();
  await expect(panel).toHaveCount(0, { timeout: 20_000 });
}

const MAILPIT_URL = process.env.E2E_MAILPIT_URL ?? "http://localhost:8025";

/**
 * 사용자 화면에서 새 사용자로 가입한다. 인증 코드는 개발용 메일함(Mailpit)에서 읽는다 (ADR 0044).
 * 가입하면 바로 로그인돼 열려던 화면으로 돌아온다
 */
export async function signUp(user: Page) {
  const loginId = `e2e_${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;
  const email = `${loginId}@example.com`;
  await user.goto("/");
  // 사용자 화면의 홈은 로그인하지 않아도 보인다
  await user.getByRole("banner").getByRole("button", { name: "로그인 / 회원가입" }).click();
  await expect(user).toHaveURL(/\/signin/);
  await user.getByRole("link", { name: "회원가입" }).click();
  // 로그인·가입 화면 모두 "아이디" 칸이 있어, 가입 화면으로 바뀌기 전에 입력하면 로그인 화면 칸에 들어간다
  await expect(user.getByRole("heading", { name: "회원가입" })).toBeVisible();
  await user.getByLabel("아이디").fill(loginId);
  await user.getByLabel("비밀번호", { exact: true }).fill("e2e-password");
  await user.getByLabel("이메일").fill(email);
  await user.getByRole("button", { name: "코드 받기" }).click();
  await expect(user.getByRole("status")).toContainText("코드를 보냈습니다");
  await user.getByLabel("인증 코드").fill(await mailCode(user, email));
  await user.getByRole("button", { name: "가입하고 로그인" }).click();
}

/** 가입 축하 포인트 계정이 생길 때까지 기다린다 (시나리오 13). 로그인이 끝난 뒤에 화면을 옮긴다 */
export async function waitForWelcomePoints(user: Page) {
  await expect(user.getByRole("banner").getByRole("button", { name: "로그아웃" })).toBeVisible({
    timeout: 15_000,
  });
  await expect(async () => {
    await user.goto("/points");
    await expect(user.getByText("1,000P", { exact: true })).toBeVisible({ timeout: 1_000 });
  }).toPass({ timeout: 20_000 });
}

async function mailCode(page: Page, email: string): Promise<string> {
  const res = await page.request.get(`${MAILPIT_URL}/api/v1/search`, {
    params: { query: `to:${email}`, limit: 1 },
  });
  const { messages } = (await res.json()) as { messages: { Subject: string }[] };
  return messages[0].Subject.replace(/\D/g, "");
}
