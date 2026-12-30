import { useState } from "react";
import { Link, useSearchParams } from "react-router";

import { leave } from "@/lib/base";
import type { CsrfToken } from "@/lib/csrf";
import { sendSignUpCode } from "@/lib/email-code";
import { LOGIN_ID_PATTERN, LOGIN_ID_RULE, loginIdProblem } from "@/lib/login-id";
import { type RegisterErrors, registerErrors } from "@/lib/messages";
import { signUp } from "@/lib/sign-up";

import { AuthForm } from "./auth-form";
import { EmailCodeFields } from "./email-code-fields";
import { Field, NewPasswordField } from "./fields";

/**
 * 회원가입. auth-service 의 POST signup 이 회원 + UserRegistered(포인트 계정) 를 만들고 바로 로그인한 뒤,
 * 로그인하려던 화면이 있으면 그리로 이어 보낸다. fetch 로 보내 거절돼도 입력이 모두 남는다.
 * 형식 검사는 브라우저가 먼저 하고, 규칙의 원본은 서버(도메인)다.
 * 이메일 인증을 쓰는 환경이면 메일로 받은 코드를 함께 보낸다 (ADR 0044)
 */
export function RegisterPage({
  goTo = leave,
}: {
  /** 화면 이동 (테스트에서 바꾼다) */
  goTo?: (url: string) => void;
}) {
  const [params] = useSearchParams();
  // 배포 전에 열어 둔 옛 화면은 폼으로 보내 register?error=… 로 돌아온다
  const [errors, setErrors] = useState<RegisterErrors>(() => registerErrors(params.get("error")));
  const [loginIdError, setLoginIdError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(form: HTMLFormElement, csrf: CsrfToken) {
    const data = new FormData(form);
    const text = (name: string) => String(data.get(name) ?? "");
    setBusy(true);
    setErrors({});
    const result = await signUp(csrf, {
      loginId: text("loginId"),
      password: text("password"),
      email: text("email"),
      emailCode: text("emailCode"),
    });
    if (result.ok) {
      goTo(result.redirectTo);
      return; // 화면을 떠나는 동안 버튼을 다시 누르지 못하게 둔다
    }
    setErrors(result.errors);
    setBusy(false);
  }

  function checkLoginId(value: string, typing: boolean) {
    setLoginIdError(loginIdProblem(value, typing));
  }

  return (
    <AuthForm
      title="회원가입"
      submitLabel={busy ? "가입하는 중" : "가입하고 로그인"}
      busy={busy}
      social
      error={errors.form ?? null}
      onSubmit={(form, csrf) => void submit(form, csrf)}
      footer={
        <>
          이미 계정이 있으면{" "}
          <Link to="/signin" className="text-foreground underline underline-offset-4">
            로그인
          </Link>
        </>
      }
    >
      {(csrf) => (
        <>
          <Field
            id="loginId"
            name="loginId"
            label="아이디"
            autoComplete="username"
            autoCapitalize="none"
            spellCheck={false}
            autoFocus
            pattern={LOGIN_ID_PATTERN}
            title={LOGIN_ID_RULE}
            hint={LOGIN_ID_RULE}
            error={loginIdError ?? errors.loginId}
            onChange={(event) => {
              checkLoginId(event.target.value, true);
              // 겹친 아이디를 고치기 시작하면 앞 오류를 지운다
              setErrors((e) => ({ ...e, loginId: undefined }));
            }}
            onBlur={(event) => checkLoginId(event.target.value, false)}
          />
          <NewPasswordField id="password" name="password" label="비밀번호" />
          {csrf?.emailVerification && (
            <EmailCodeFields
              sendCode={(email) => sendSignUpCode(csrf, email)}
              emailError={errors.email}
              codeError={errors.emailCode}
              onSent={() => setErrors((e) => ({ ...e, email: undefined, emailCode: undefined }))}
            />
          )}
        </>
      )}
    </AuthForm>
  );
}
