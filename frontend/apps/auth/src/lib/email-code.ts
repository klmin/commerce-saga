import { type CsrfToken, isSessionStoreUnavailable } from "./csrf";

/** retryAfter: 다시 보낼 수 있을 때까지 남은 초 */
export type SendCodeResult =
  { sent: true; retryAfter: number } | { sent: false; message: string; retryAfter: number };

/** 서버의 다시 보내기 간격 (auth.email-verification.resend-interval, ADR 0044) */
const RESEND_SECONDS = 60;

/** 가입 인증 코드를 메일로 보내 달라고 한다. 이미 가입된 이메일이어도 서버의 답은 같다. 가입 여부는 코드를 맞힌 뒤에만 알 수 있다 */
export function sendSignUpCode(csrf: CsrfToken, email: string): Promise<SendCodeResult> {
  return sendCode("account/email-codes", csrf, email);
}

/** 비밀번호 재설정 코드. 가입되지 않은 이메일이어도 서버의 답은 같다 */
export function sendResetCode(csrf: CsrfToken, email: string): Promise<SendCodeResult> {
  return sendCode("account/password-resets/codes", csrf, email);
}

/** 소셜 첫 로그인의 가입 마무리 코드. 가입된 이메일이어도 서버의 답은 같다 */
export function sendSocialCode(csrf: CsrfToken, email: string): Promise<SendCodeResult> {
  return sendCode("social/signup/codes", csrf, email);
}

/** 내 계정에 등록할 이메일의 코드. 다른 회원의 이메일이어도 서버의 답은 같다 */
export function sendAccountCode(csrf: CsrfToken, email: string): Promise<SendCodeResult> {
  return sendCode("account/email/codes", csrf, email);
}

/** path 는 `<base href>` 기준 상대 경로 */
async function sendCode(path: string, csrf: CsrfToken, email: string): Promise<SendCodeResult> {
  const failed = (message: string, retryAfter = 0): SendCodeResult => ({
    sent: false,
    message,
    retryAfter,
  });
  let res: Response;
  try {
    res = await fetch(path, {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", [csrf.headerName]: csrf.token },
      body: JSON.stringify({ email }),
    });
  } catch {
    return failed("로그인 서버에 연결하지 못했습니다. 다시 시도해 주세요.");
  }
  if (res.ok) {
    return { sent: true, retryAfter: RESEND_SECONDS };
  }
  if (res.status === 429) {
    const seconds = Number(res.headers.get("Retry-After")) || RESEND_SECONDS;
    return failed(
      seconds > RESEND_SECONDS
        ? `인증 메일을 너무 많이 요청했습니다. ${Math.ceil(seconds / 60)}분 뒤에 다시 시도해 주세요.`
        : "방금 코드를 보냈습니다. 잠시 뒤에 다시 받을 수 있습니다.",
      seconds,
    );
  }
  if (res.status === 400) {
    return failed("이메일 형식을 확인해 주세요.");
  }
  if (res.status === 404) {
    return failed("시간이 지나 이어서 할 수 없습니다. 소셜 로그인을 다시 해 주세요.");
  }
  if (res.status === 403) {
    return failed("화면을 연 지 오래되었습니다. 새로고침한 뒤 다시 시도해 주세요.");
  }
  return failed(
    (await isSessionStoreUnavailable(res))
      ? "로그인 정보를 잠시 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."
      : "메일을 보내지 못했습니다. 다시 보내기를 눌러 주세요.",
  );
}
