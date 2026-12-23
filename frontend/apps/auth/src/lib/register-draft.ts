/**
 * 가입이 거절돼 화면이 다시 열릴 때(register?error=…) 되살릴 입력. 폼 POST 라 화면 상태가 사라지기 때문이다.
 * 이 탭에만 두고, 오류 없이 연 가입 화면에서는 지운다. 비밀번호와 코드는 담지 않는다
 */
export type RegisterDraft = { loginId: string; email: string };

const KEY = "register-draft";
const EMPTY: RegisterDraft = { loginId: "", email: "" };

export function saveDraft(form: HTMLFormElement): void {
  const data = new FormData(form);
  const text = (name: string) => String(data.get(name) ?? "");
  try {
    sessionStorage.setItem(
      KEY,
      JSON.stringify({ loginId: text("loginId"), email: text("email") } satisfies RegisterDraft),
    );
  } catch {
    // 저장소를 쓸 수 없는 브라우저면 다시 입력한다
  }
}

export function loadDraft(): RegisterDraft {
  try {
    return { ...EMPTY, ...(JSON.parse(sessionStorage.getItem(KEY) ?? "{}") as object) };
  } catch {
    return EMPTY;
  }
}

export function clearDraft(): void {
  try {
    sessionStorage.removeItem(KEY);
  } catch {
    // 위와 같다
  }
}
