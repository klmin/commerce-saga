import { type CsrfToken, isSessionStoreUnavailable } from "./csrf";
import { type RegisterErrors, registerErrors } from "./messages";
import { DUPLICATE_EMAIL, DUPLICATE_LOGIN_ID, INVALID_CODE, problemType } from "./problem";

export type SignUpResult = { ok: true; redirectTo: string } | { ok: false; errors: RegisterErrors };

/** 거절 이유(type) → 가입 오류 코드 */
const REASONS = new Map<unknown, string>([
  [DUPLICATE_LOGIN_ID, "duplicate"],
  [DUPLICATE_EMAIL, "email"],
  [INVALID_CODE, "code"],
]);

/** 가입하고 로그인한다 (POST signup, 상대 경로). redirectTo 로 가면 로그인이 이어진다 */
export async function signUp(
  csrf: CsrfToken,
  body: { loginId: string; password: string; email: string; emailCode: string },
): Promise<SignUpResult> {
  const failed = (form: string): SignUpResult => ({ ok: false, errors: { form } });
  let res: Response;
  try {
    res = await fetch("signup", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", [csrf.headerName]: csrf.token },
      body: JSON.stringify(body),
    });
  } catch {
    return failed("로그인 서버에 연결하지 못했습니다. 다시 시도해 주세요.");
  }
  if (res.ok) {
    const redirectTo = await redirectOf(res);
    return redirectTo ? { ok: true, redirectTo } : failed(TRY_LATER);
  }
  if (res.status === 400 || res.status === 409) {
    return { ok: false, errors: registerErrors(REASONS.get(await problemType(res)) ?? "invalid") };
  }
  if (res.status === 403) {
    return failed("화면을 연 지 오래되었습니다. 새로고침한 뒤 다시 시도해 주세요.");
  }
  return failed(
    (await isSessionStoreUnavailable(res))
      ? "로그인 정보를 잠시 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."
      : TRY_LATER,
  );
}

const TRY_LATER = "가입하지 못했습니다. 잠시 후 다시 시도해 주세요.";

/** 배포 중의 옛 서버는 JSON 을 모르고 가입 화면(HTML)으로 돌려보낸다. 그때는 null */
async function redirectOf(res: Response): Promise<string | null> {
  try {
    const { redirectTo } = (await res.json()) as { redirectTo?: unknown };
    return typeof redirectTo === "string" ? redirectTo : null;
  } catch {
    return null;
  }
}
