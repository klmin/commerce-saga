import { useCallback, useEffect, useState } from "react";

/** auth-service 가 SSO 세션에 둔 CSRF 토큰 (GET csrf 의 본문, 설계 문서 4절) */
export type CsrfToken = {
  parameterName: string;
  token: string;
  headerName: string;
  /** 가입할 때 이메일 인증을 하는 환경인지 (ADR 0044) */
  emailVerification: boolean;
  /** 켜진 소셜 로그인 회사 (예: google) */
  socialProviders: string[];
};

/** auth-service 가 세션 저장소(Redis)를 잠시 쓸 수 없다고 답한 503 의 type (ADR 0036) */
export const SESSION_STORE_UNAVAILABLE = "urn:commerce-saga:problem:session-store-unavailable";

/** 세션 저장소(Redis)가 잠시 멈췄다. 로그인 서버가 꺼진 것이 아니라 잠시 뒤 다시 하면 된다 */
export class SessionStoreUnavailableError extends Error {
  constructor() {
    super("로그인 정보를 잠시 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    this.name = "SessionStoreUnavailableError";
  }
}

/** 503 이고 본문 type 이 세션 저장소 오류인지 (다른 503 은 아니다) */
export async function isSessionStoreUnavailable(res: Response): Promise<boolean> {
  if (res.status !== 503) {
    return false;
  }
  try {
    const body: unknown = await res.clone().json();
    return (
      typeof body === "object" &&
      body !== null &&
      (body as { type?: unknown }).type === SESSION_STORE_UNAVAILABLE
    );
  } catch {
    return false;
  }
}

/**
 * CSRF 토큰을 받는다. 주소는 앞 `/` 없는 상대 경로(`csrf`)라 `<base href>` 기준이다: 호스트 방식 `/csrf`, 경로 방식 `/auth/csrf`
 * (설계 문서 7-4). 토큰은 세션 쿠키(AUTH_SESSION)에 묶여 있어 같은 출처로 쿠키와 함께 부른다
 */
export async function fetchCsrf(fetcher: typeof fetch = fetch): Promise<CsrfToken> {
  const res = await fetcher("csrf", {
    credentials: "same-origin",
    cache: "no-store",
    headers: { Accept: "application/json" },
  });
  if (await isSessionStoreUnavailable(res)) {
    throw new SessionStoreUnavailableError();
  }
  if (!res.ok) {
    throw new Error(`csrf ${res.status}`);
  }
  const body: unknown = await res.json();
  if (
    typeof body !== "object" ||
    body === null ||
    typeof (body as CsrfToken).parameterName !== "string" ||
    typeof (body as CsrfToken).token !== "string"
  ) {
    throw new Error("csrf 응답 형식");
  }
  const { parameterName, token, headerName, emailVerification, socialProviders } =
    body as Partial<CsrfToken>;
  // 헤더 이름은 fetch 로 보내는 요청(기기 로그아웃)에 쓴다. 폼은 parameterName
  return {
    parameterName: parameterName!,
    token: token!,
    headerName: typeof headerName === "string" ? headerName : "X-CSRF-TOKEN",
    emailVerification: emailVerification === true,
    socialProviders: Array.isArray(socialProviders) ? socialProviders : [],
  };
}

let pending: Promise<CsrfToken> | null = null;

/**
 * 동시에 부르면 요청 하나를 같이 쓴다. 세션이 없는 브라우저가 둘을 함께 보내면 세션도 둘이 생겨, 받은 토큰과 남은 쿠키가
 * 어긋날 수 있다(개발 모드의 StrictMode 는 effect 를 두 번 돌린다)
 */
export function fetchCsrfOnce(): Promise<CsrfToken> {
  pending ??= fetchCsrf().finally(() => {
    pending = null;
  });
  return pending;
}

export type CsrfState =
  | { status: "loading" }
  | { status: "ready"; csrf: CsrfToken }
  | { status: "error"; retry: () => void; unavailable: boolean };

/** 화면을 열 때 한 번 받는다. 실패하면 다시 시도할 수 있다 (unavailable: 세션 저장소가 잠시 멈춤) */
export function useCsrf(): CsrfState {
  const [attempt, setAttempt] = useState(0);
  const [state, setState] = useState<
    | { status: "loading" }
    | { status: "ready"; csrf: CsrfToken }
    | { status: "error"; unavailable: boolean }
  >({ status: "loading" });
  const retry = useCallback(() => {
    setState({ status: "loading" });
    setAttempt((n) => n + 1);
  }, []);

  useEffect(() => {
    let active = true;
    fetchCsrfOnce().then(
      (csrf) => active && setState({ status: "ready", csrf }),
      (error: unknown) =>
        active &&
        setState({ status: "error", unavailable: error instanceof SessionStoreUnavailableError }),
    );
    return () => {
      active = false;
    };
  }, [attempt]);

  return state.status === "error" ? { ...state, retry } : state;
}
