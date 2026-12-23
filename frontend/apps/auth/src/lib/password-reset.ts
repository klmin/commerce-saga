import { type CsrfToken, isSessionStoreUnavailable } from "./csrf";

/** field 가 있으면 그 칸 아래에, 없으면 폼 위에 보인다 */
export type ResetError = { field?: "emailCode"; message: string };

/** auth-service 가 틀리거나 만료된 코드를 다른 400 과 구분해 주는 type (PasswordResetController) */
const INVALID_CODE = "urn:commerce-saga:problem:invalid-email-code";

/** 새 비밀번호로 바꾼다 (POST account/password-resets, 상대 경로). 성공하면 null */
export async function resetPassword(
  csrf: CsrfToken,
  body: { email: string; emailCode: string; newPassword: string },
): Promise<ResetError | null> {
  let res: Response;
  try {
    res = await fetch("account/password-resets", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", [csrf.headerName]: csrf.token },
      body: JSON.stringify(body),
    });
  } catch {
    return { message: "로그인 서버에 연결하지 못했습니다. 다시 시도해 주세요." };
  }
  if (res.ok) {
    return null;
  }
  if (res.status === 400) {
    return (await problemType(res)) === INVALID_CODE
      ? {
          field: "emailCode",
          message:
            "인증 코드가 맞지 않거나 만료되었습니다. 다시 확인하거나 코드를 새로 받아 주세요.",
        }
      : { message: "이메일 형식과 비밀번호 길이(8~64자)를 확인해 주세요." };
  }
  if (res.status === 403) {
    return { message: "화면을 연 지 오래되었습니다. 새로고침한 뒤 다시 시도해 주세요." };
  }
  return {
    message: (await isSessionStoreUnavailable(res))
      ? "로그인 정보를 잠시 확인할 수 없습니다. 잠시 뒤 코드를 새로 받아 다시 시도해 주세요."
      : "비밀번호 재설정을 끝내지 못했습니다. 코드를 새로 받아 다시 시도해 주세요.",
  };
}

async function problemType(res: Response): Promise<unknown> {
  try {
    return ((await res.json()) as { type?: unknown } | null)?.type;
  } catch {
    return undefined;
  }
}
