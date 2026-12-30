/** auth-service 가 틀리거나 만료된 코드를 다른 400 과 구분해 주는 type */
export const INVALID_CODE = "urn:commerce-saga:problem:invalid-email-code";
/** 가입할 때 겹친 것 */
export const DUPLICATE_LOGIN_ID = "urn:commerce-saga:problem:duplicate-login-id";
export const DUPLICATE_EMAIL = "urn:commerce-saga:problem:duplicate-email";
export const INVALID_CODE_MESSAGE =
  "인증 코드가 맞지 않거나 만료되었습니다. 다시 확인하거나 코드를 새로 받아 주세요.";

/** 오류 응답(Problem Details)의 type */
export async function problemType(res: Response): Promise<unknown> {
  try {
    return ((await res.json()) as { type?: unknown } | null)?.type;
  } catch {
    return undefined;
  }
}
