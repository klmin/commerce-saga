// auth-service 가 돌려보내는 오류 코드 → 화면 문구

import { INVALID_CODE_MESSAGE } from "./problem";

/** 로그인 실패면 signin?error, 잠기면 signin?error=locked, 소셜 로그인을 취소했거나 실패하면 signin?error=social */
export function signInError(error: string | null): string | null {
  if (error === null) {
    return null;
  }
  switch (error) {
    case "locked":
      return "로그인 실패가 많아 잠시 잠겼습니다. 잠시 뒤 다시 시도해 주세요.";
    case "social":
      return "소셜 로그인을 끝내지 못했습니다. 다시 시도해 주세요.";
    default:
      return "아이디 또는 비밀번호가 맞지 않습니다.";
  }
}

/** 소셜 계정 연결을 끝내지 못했으면 my-account?error=in-use|already-linked|social (ADR 0044 5절) */
export function linkError(error: string | null): string | null {
  switch (error) {
    case null:
      return null;
    case "in-use":
      return "이미 다른 계정에 연결된 소셜 계정입니다. 그 계정으로 로그인해 해제한 뒤 연결하세요.";
    case "already-linked":
      return "같은 회사의 소셜 계정이 이미 연결돼 있습니다. 해제한 뒤 연결해 주세요.";
    default:
      return "소셜 계정을 연결하지 못했습니다. 다시 시도해 주세요.";
  }
}

/** 가입 오류. 어느 칸의 문제인지 알면 그 칸 아래에, 모르면(form) 폼 위에 보인다 */
export type RegisterErrors = Partial<Record<"loginId" | "email" | "emailCode" | "form", string>>;

/** 가입이 거절된 이유. 폼으로 보낸 가입은 register?error=duplicate|email|code|invalid 로 돌아온다. email 은 코드를 맞힌 뒤에만 온다 (ADR 0044) */
export function registerErrors(error: string | null): RegisterErrors {
  switch (error) {
    case null:
      return {};
    case "duplicate":
      return { loginId: "이미 사용 중인 아이디입니다." };
    case "email":
      return { email: "이미 가입된 이메일입니다. 로그인하거나 비밀번호를 재설정해 주세요." };
    case "code":
      return { emailCode: INVALID_CODE_MESSAGE };
    default:
      return { form: "아이디와 비밀번호가 규칙에 맞는지 확인해 주세요." };
  }
}
