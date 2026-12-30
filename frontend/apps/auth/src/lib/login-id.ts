/** 아이디 규칙 (원본은 auth-service 의 User) */
export const LOGIN_ID_PATTERN = "[a-z0-9_]{4,30}";
export const LOGIN_ID_RULE = "영문 소문자·숫자·밑줄(_) 4~30자";

/** 입력하는 동안 알려 줄 잘못. 아직 짧은 것은 다 입력했을 때(typing 이 아닐 때)만 알린다 */
export function loginIdProblem(value: string, typing: boolean): string | null {
  if (/[^a-z0-9_]/.test(value)) {
    return "영문 소문자·숫자·밑줄(_)만 쓸 수 있습니다.";
  }
  if (value.length > 30) {
    return "30자까지 쓸 수 있습니다.";
  }
  return !typing && value.length > 0 && value.length < 4 ? "4자 이상 입력해 주세요." : null;
}
