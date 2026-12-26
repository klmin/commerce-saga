// Gateway(BFF) 호출. 토큰은 모른다: 같은 출처의 /api 를 세션 쿠키(GW_SESSION)로 부르고, Gateway 가 토큰을 붙여 서비스로 넘긴다 (ADR 0017).
// 주소는 루트 절대 경로(/api/…)로 쓴다. 상대 경로면 경로 방식에서 /admin/api 가 된다 (설계 문서 7-4)

/** 백엔드 오류 응답 (RFC 9457 Problem Details) */
export type ProblemDetail = {
  /** 오류 종류 (예: SESSION_STORE_UNAVAILABLE) */
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  errors?: { field: string; message: string }[];
  /** 주문 가격이 바뀌었을 때(409) 요청한 상품의 지금 가격 (ADR 0016). productId 는 UUID 문자열 (ADR 0018) */
  currentPrices?: { productId: string; price: number }[];
  /** 주문 전 재고 확인에서 모자랄 때(409) 모자란 상품과 확인한 순간의 가용 수량 (ADR 0025) */
  insufficientStock?: { productId: string; requested: number; available: number }[];
  /** 주문 전 쿠폰 확인에서 고른 쿠폰을 쓸 수 없을 때(409) 이유 (Saga 쿠폰 단계 실패 사유와 같은 값, ADR 0030) */
  couponRejection?: string;
  /** 거절 이유 코드 (예: 재입고 알림 신청의 ALREADY_IN_STOCK·TOO_MANY, ADR 0026) */
  reason?: string;
  /** 오류 코드 (예: 결제 인증 제출의 NOT_AWAITING_PAYMENT·PAYMENT_KEY_MISMATCH·AMOUNT_MISMATCH, ADR 0043) */
  code?: string;
};

export class ApiError extends Error {
  constructor(
    readonly status: number,
    message: string,
    /** 응답 본문 (Problem Details 가 아니면 없음) */
    readonly problem?: ProblemDetail,
  ) {
    super(message);
    this.name = "ApiError";
  }
}

/**
 * Gateway 가 세션 저장소(Redis)를 잠시 쓸 수 없다(503 + Retry-After, ADR 0036). 세션은 그대로라 로그인을 시작하지 않는다.
 * 조회는 잠시 뒤 다시 하고(createQueryClient), 상태를 바꾸는 요청은 자동으로 다시 보내지 않는다(사용자가 다시 누른다)
 */
export const SESSION_STORE_UNAVAILABLE = "urn:commerce-saga:problem:session-store-unavailable";

/** 세션 저장소를 잠시 쓸 수 없어 실패한 요청인지 (본문 type 으로 판단, 다른 503 은 아니다) */
export function isSessionStoreUnavailable(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    error.status === 503 &&
    error.problem?.type === SESSION_STORE_UNAVAILABLE
  );
}

export async function toApiError(res: Response): Promise<ApiError> {
  // 화면에 상태 코드(숫자)를 보이지 않는다. 코드는 ApiError.status 에 남는다
  let message = "요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.";
  let problem: ProblemDetail | undefined;
  try {
    problem = (await res.json()) as ProblemDetail;
    // title 은 "Internal Server Error" 같은 영어 상태 이름이라 쓰지 않는다
    message = problem.detail ?? message;
    if (problem.errors?.length) {
      message += ` (${problem.errors.map((e) => `${e.field}: ${e.message}`).join(", ")})`;
    }
  } catch {
    // JSON 이 아니면 기본 메시지
  }
  return new ApiError(res.status, message, problem);
}

/** Gateway 가 쿠키 XSRF-TOKEN 으로 준 CSRF 토큰. 상태를 바꾸는 요청에 헤더·폼 값으로 돌려보낸다 */
export function xsrfToken(cookies: string = document.cookie): string | undefined {
  for (const part of cookies.split(";")) {
    const [name, ...value] = part.trim().split("=");
    if (name === "XSRF-TOKEN") {
      return decodeURIComponent(value.join("="));
    }
  }
  return undefined;
}

/**
 * 로그인 시작 주소. 클라이언트 이름은 쓰지 않는다(auto: Gateway 가 호스트로 고른다). 로그인 뒤 돌아올 곳은 지금 화면의
 * 전체 경로(앞 경로 포함)라 경로 방식에서도 그대로 맞는다 (설계 문서 7-3 "로그인 뒤 돌아갈 곳")
 */
export function loginUrl(returnTo: string): string {
  return `/oauth2/authorization/auto?return_to=${encodeURIComponent(returnTo)}`;
}

/** 화면 이동 (테스트에서 바꿔 끼운다) */
export const browser = {
  currentPath(): string {
    return window.location.pathname + window.location.search;
  },
  assign(url: string): void {
    window.location.assign(url);
  },
  /** 지금 주소를 기록에 남기지 않고 이동 */
  replace(url: string): void {
    window.location.replace(url);
  },
  reload(): void {
    window.location.reload();
  },
};

/** 로그인이 실패해 돌아왔다(Gateway 가 홈의 ?login_error 로 보냄). 다시 자동으로 로그인하지 않는다 */
export class LoginFailedError extends Error {
  constructor() {
    super("로그인하지 못했습니다. 잠시 뒤 다시 시도해 주세요.");
    this.name = "LoginFailedError";
  }
}

const LOGIN_ERROR = "login_error";

function splitPath(path: string): { pathname: string; params: URLSearchParams } {
  const i = path.indexOf("?");
  return i < 0
    ? { pathname: path, params: new URLSearchParams() }
    : { pathname: path.slice(0, i), params: new URLSearchParams(path.slice(i + 1)) };
}

/** 로그인이 실패해 돌아온 화면인지 */
export function loginFailed(): boolean {
  return splitPath(browser.currentPath()).params.has(LOGIN_ERROR);
}

/** ?login_error 를 뺀 경로 (다시 로그인한 뒤 돌아올 곳) */
export function withoutLoginError(path: string): string {
  const { pathname, params } = splitPath(path);
  params.delete(LOGIN_ERROR);
  const query = params.toString();
  return query ? `${pathname}?${query}` : pathname;
}

/**
 * 세션이 없거나 끝났다(401). 로그인을 시작한다. SSO 세션이 남아 있으면 화면 없이 바로 돌아온다.
 * 로그인이 실패해 ?login_error 로 돌아온 화면이면 자동으로 다시 가지 않고 LoginFailedError 를 낸다:
 * 토큰 교환이 계속 실패하는데 SSO 세션이 남아 있으면 로그인과 콜백 사이를 끝없이 오가기 때문이다.
 * 사용자가 "로그인"을 누르면 force 로 부른다
 */
export function startLogin(force = false, { replace = false } = {}): Promise<never> {
  if (!force && loginFailed()) {
    return Promise.reject(new LoginFailedError());
  }
  // 뒤로 가기로 이 화면이 그대로 되살아나면 끝나지 않는 아래 Promise 를 기다리던 버튼이 잠긴 채라 새로 읽는다
  window.addEventListener("pageshow", (event) => {
    if (event.persisted) {
      browser.reload();
    }
  });
  const url = loginUrl(withoutLoginError(browser.currentPath()));
  if (replace) {
    browser.replace(url);
  } else {
    browser.assign(url);
  }
  // 화면이 넘어갈 때까지 기다린다 (오류 화면이 잠깐 보이지 않게)
  return new Promise<never>(() => {});
}

const SAFE_METHODS = new Set(["GET", "HEAD", "OPTIONS"]);

/** 세션이 없으면(401) 로그인을 시작한다 */
export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const res = await send(path, init);
  return res.status === 401 ? startLogin() : read<T>(res);
}

/** 세션이 없으면(401) 로그인을 시작하지 않고 null */
export async function apiIfSignedIn<T>(path: string): Promise<T | null> {
  const res = await send(path);
  return res.status === 401 ? null : read<T>(res);
}

/**
 * 로그인하지 않아도 보는 화면의 곁들임 정보(평점 등). 401 도 다른 실패처럼 ApiError 로 낸다: 배포 중이거나 되돌린
 * 옛 서버가 아직 로그인을 요구해도 보던 화면이 로그인으로 넘어가지 않게
 */
export async function publicApi<T>(path: string): Promise<T> {
  return read<T>(await send(path));
}

/** 결과를 기다리거나 보여 주지 않는 기록용 POST. 실패해도(401 포함) 화면은 그대로다 */
export async function report(path: string): Promise<void> {
  try {
    await send(path, { method: "POST" });
  } catch {
    // 방문 기록 같은 것은 못 남겨도 쓰는 사람에게 알릴 일이 아니다
  }
}

function send(path: string, init: RequestInit = {}): Promise<Response> {
  const method = (init.method ?? "GET").toUpperCase();
  const headers = new Headers(init.headers);
  headers.set("Accept", "application/json");
  // FormData(파일 업로드)는 브라우저가 boundary 를 붙인 multipart 형식을 정한다
  if (init.body !== undefined && !(init.body instanceof FormData) && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  if (!SAFE_METHODS.has(method)) {
    const token = xsrfToken();
    if (token) {
      headers.set("X-XSRF-TOKEN", token);
    }
  }
  // 백엔드가 응답하지 않을 때 화면이 계속 로딩 상태로 남지 않게
  const timeout = AbortSignal.timeout(10_000);
  const signal = init.signal ? AbortSignal.any([timeout, init.signal]) : timeout;

  return fetch(path, { ...init, method, headers, signal, credentials: "same-origin" });
}

async function read<T>(res: Response): Promise<T> {
  if (!res.ok) {
    throw await toApiError(res);
  }
  // 204 No Content 등 본문이 없는 응답
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
