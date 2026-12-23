import { type CsrfToken, isSessionStoreUnavailable, SessionStoreUnavailableError } from "./csrf";
import { NotSignedInError } from "./devices";
import { INVALID_CODE, INVALID_CODE_MESSAGE, problemType } from "./problem";

/** 내 계정 (auth-service GET account/profile). loginId 가 없으면 소셜로만 가입한 회원이다 */
export type Account = {
  nickname: string;
  loginId: string | null;
  email: string | null;
  identities: { provider: string; linkedAt: string }[];
};

/** 서버가 거절했다. 다시 읽을 필요가 있으면(409: 그사이 상태가 바뀜) stale */
export class AccountError extends Error {
  readonly stale: boolean;

  constructor(message: string, stale = false) {
    super(message);
    this.stale = stale;
  }
}

export async function loadAccount(): Promise<Account> {
  const res = await request("account/profile", { method: "GET" });
  return (await res.json()) as Account;
}

/** 서버가 공백을 다듬은 닉네임을 준다 */
export async function changeNickname(csrf: CsrfToken, nickname: string): Promise<string> {
  const res = await send(csrf, "PUT", "account/nickname", { nickname }, (status) =>
    status === 400
      ? "사용할 수 없는 닉네임입니다. 한글·영문·숫자·공백·밑줄 2~20자로 정해 주세요."
      : undefined,
  );
  return ((await res.json()) as { nickname: string }).nickname;
}

export async function registerEmail(
  csrf: CsrfToken,
  body: { email: string; emailCode: string },
): Promise<void> {
  await send(csrf, "POST", "account/email", body, (status, type) => {
    if (status === 409) {
      return "이미 다른 계정에서 쓰는 이메일입니다. 다른 이메일을 넣어 주세요.";
    }
    return type === INVALID_CODE ? INVALID_CODE_MESSAGE : undefined;
  });
}

/** 연결하겠다고 서버에 알린다. 이어서 `social/authorization/{provider}` 로 가면 돌아와서 연결된다 */
export async function startLink(csrf: CsrfToken, provider: string): Promise<void> {
  await send(csrf, "POST", `account/identities/${provider}`);
}

export async function unlink(csrf: CsrfToken, provider: string): Promise<void> {
  await send(csrf, "DELETE", `account/identities/${provider}`, undefined, (status) =>
    status === 409 ? "하나뿐인 로그인 수단은 해제할 수 없습니다." : undefined,
  );
}

type Explain = (status: number, type: unknown) => string | undefined;

function send(
  csrf: CsrfToken,
  method: string,
  path: string,
  body?: unknown,
  explain?: Explain,
): Promise<Response> {
  return request(
    path,
    {
      method,
      headers: { "Content-Type": "application/json", [csrf.headerName]: csrf.token },
      body: body === undefined ? undefined : JSON.stringify(body),
    },
    explain,
  );
}

/** path 는 `<base href>` 기준 상대 경로. explain: 그 요청만의 거절 이유 */
async function request(path: string, init: RequestInit, explain?: Explain): Promise<Response> {
  let res: Response;
  try {
    res = await fetch(path, {
      credentials: "same-origin",
      cache: "no-store",
      ...init,
      headers: { Accept: "application/json", ...init.headers },
    });
  } catch {
    throw new AccountError("로그인 서버에 연결하지 못했습니다. 다시 시도해 주세요.");
  }
  if (res.ok) {
    return res;
  }
  if (await isSessionStoreUnavailable(res)) {
    throw new SessionStoreUnavailableError();
  }
  if (res.status === 401) {
    throw new NotSignedInError();
  }
  const reason = explain?.(res.status, await problemType(res));
  if (reason) {
    throw new AccountError(reason, res.status === 409);
  }
  if (res.status === 403) {
    throw new AccountError("화면을 연 지 오래되었습니다. 새로고침한 뒤 다시 시도해 주세요.");
  }
  throw new AccountError("처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");
}
