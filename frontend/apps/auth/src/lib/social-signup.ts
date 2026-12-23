import { type CsrfToken, isSessionStoreUnavailable } from "./csrf";
import { INVALID_CODE, INVALID_CODE_MESSAGE, problemType } from "./problem";

/** 소셜 로그인은 했지만 아직 회원이 아닌 상태 (auth-service 의 세션에 있다, ADR 0044 4절) */
export type PendingSocial = {
  provider: string;
  /** 회사가 알려 준 이메일. 인증한 뒤에는 인증한 이메일 */
  email: string | null;
  verified: boolean;
  /** 인증한 이메일의 계정이 이미 있다: 새로 가입하지 못하고 연결만 할 수 있다 */
  registered: boolean;
  /** 채워 둘 무작위 이름 */
  nickname: string;
};

/** field 가 있으면 그 칸 아래에, 없으면 폼 위에 보인다 */
export type SocialError = { field?: "emailCode" | "nickname"; message: string };

/**
 * expired: 소셜 로그인부터 다시 해야 한다.
 * conflict: 그사이 단계가 바뀌었다(이메일이 가입됨 등). 상태를 다시 읽는다
 */
export type SocialResult<T> =
  | { ok: true; value: T }
  | { ok: false; reason: "expired" | "conflict" | "error"; error: SocialError };

const EXPIRED = "시간이 지나 이어서 할 수 없습니다. 소셜 로그인을 다시 해 주세요.";

export function loadPending(): Promise<SocialResult<PendingSocial>> {
  return call<PendingSocial>("social/signup", { method: "GET" }, { message: EXPIRED });
}

export function verifyEmail(
  csrf: CsrfToken,
  body: { email: string; emailCode: string },
): Promise<SocialResult<PendingSocial>> {
  return post("social/signup/email", csrf, body, { message: "이메일 형식을 확인해 주세요." });
}

/** 새 회원으로 가입하고 로그인한다. redirectTo 로 가면 로그인이 이어진다 */
export function signUpSocial(
  csrf: CsrfToken,
  nickname: string,
): Promise<SocialResult<{ redirectTo: string }>> {
  return post(
    "social/signup",
    csrf,
    { nickname },
    {
      field: "nickname",
      message: "사용할 수 없는 닉네임입니다. 한글·영문·숫자·공백·밑줄 2~20자로 정해 주세요.",
    },
  );
}

/** 인증한 이메일의 기존 계정에 연결하고 로그인한다 */
export function linkSocial(csrf: CsrfToken): Promise<SocialResult<{ redirectTo: string }>> {
  return post("social/signup/link", csrf, {}, { message: "연결하지 못했습니다." });
}

function post<T>(
  path: string,
  csrf: CsrfToken,
  body: unknown,
  invalid: SocialError,
): Promise<SocialResult<T>> {
  return call<T>(
    path,
    {
      method: "POST",
      headers: { "Content-Type": "application/json", [csrf.headerName]: csrf.token },
      body: JSON.stringify(body),
    },
    invalid,
  );
}

/** path 는 `<base href>` 기준 상대 경로. invalid: 코드 오류가 아닌 400 에 보일 문구 */
async function call<T>(
  path: string,
  init: RequestInit,
  invalid: SocialError,
): Promise<SocialResult<T>> {
  const failed = (error: SocialError, reason: "expired" | "conflict" | "error" = "error") =>
    ({ ok: false, reason, error }) as const;
  let res: Response;
  try {
    res = await fetch(path, { credentials: "same-origin", cache: "no-store", ...init });
  } catch {
    return failed({ message: "로그인 서버에 연결하지 못했습니다. 다시 시도해 주세요." });
  }
  if (res.ok) {
    return { ok: true, value: (await res.json()) as T };
  }
  switch (res.status) {
    case 400:
      return failed(
        (await problemType(res)) === INVALID_CODE
          ? { field: "emailCode", message: INVALID_CODE_MESSAGE }
          : invalid,
      );
    case 401:
      return failed({ message: "지금은 사용할 수 없는 계정입니다." });
    case 403:
      return failed({
        message: "화면을 연 지 오래되었습니다. 새로고침한 뒤 다시 시도해 주세요.",
      });
    case 404:
      return failed({ message: EXPIRED }, "expired");
    case 409:
      return failed(
        { message: "그사이 가입 상태가 바뀌었습니다. 내용을 다시 확인해 주세요." },
        "conflict",
      );
    default:
      return failed({
        message: (await isSessionStoreUnavailable(res))
          ? "로그인 정보를 잠시 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."
          : "처리하지 못했습니다. 잠시 후 다시 시도해 주세요.",
      });
  }
}
