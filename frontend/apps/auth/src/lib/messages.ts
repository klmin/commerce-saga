// auth-service 가 돌려보내는 오류 코드 → 화면 문구

/** 로그인 실패면 signin?error, 잠기면 signin?error=locked */
export function signInError(error: string | null): string | null {
  if (error === null) {
    return null;
  }
  return error === "locked"
    ? "로그인 실패가 많아 잠시 잠겼습니다. 잠시 뒤 다시 시도해 주세요."
    : "아이디 또는 비밀번호가 맞지 않습니다.";
}

/** 가입 오류. 어느 칸의 문제인지 알면 그 칸 아래에, 모르면(form) 폼 위에 보인다 */
export type RegisterErrors = Partial<Record<"loginId" | "email" | "emailCode" | "form", string>>;

/** 가입 실패면 register?error=duplicate|email|code|invalid. email 은 코드를 맞힌 뒤에만 온다 (ADR 0044) */
export function registerErrors(error: string | null): RegisterErrors {
  switch (error) {
    case null:
      return {};
    case "duplicate":
      return { loginId: "이미 사용 중인 아이디입니다." };
    case "email":
      return { email: "이미 가입된 이메일입니다. 로그인하거나 비밀번호를 재설정해 주세요." };
    case "code":
      return {
        emailCode:
          "인증 코드가 맞지 않거나 만료되었습니다. 다시 확인하거나 코드를 새로 받아 주세요.",
      };
    default:
      return { form: "아이디와 비밀번호가 규칙에 맞는지 확인해 주세요." };
  }
}
