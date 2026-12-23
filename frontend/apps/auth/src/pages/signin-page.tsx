import { useEffect } from "react";
import { Link, useSearchParams } from "react-router";

import { isSignedIn } from "@/lib/devices";
import { signInError } from "@/lib/messages";

import { AuthForm } from "./auth-form";
import { Field, PasswordField } from "./fields";

/** 화면 밖으로 이동 (기록을 남기지 않아 뒤로 가기로 로그인 화면에 돌아오지 않는다). 렌더마다 새로 만들지 않게 밖에 둔다 */
const leave = (url: string) => window.location.replace(url);

/**
 * SAS 의 로그인 화면 (formLogin loginPage). 로그인 처리는 auth-service 의 POST login.
 * 이미 로그인한 브라우저가 바로 오면 로그인 창 대신 auth-service 의 GET login 으로 보낸다(역할로 고른 앱으로 간다).
 * 앱에서 시작한 로그인은 로그인하지 않은 브라우저만 여기로 오므로 그대로 폼이다
 */
export function SignInPage({
  goTo = leave,
}: {
  /** 화면 이동 (테스트에서 바꾼다) */
  goTo?: (url: string) => void;
}) {
  const [params] = useSearchParams();
  useEffect(() => {
    let active = true;
    void isSignedIn().then((signedIn) => active && signedIn && goTo("login"));
    return () => {
      active = false;
    };
  }, [goTo]);
  return (
    <AuthForm
      title="로그인"
      action="login"
      submitLabel="로그인"
      social
      error={signInError(params.get("error"))}
      notice={params.has("reset") ? "비밀번호를 바꿨습니다. 새 비밀번호로 로그인해 주세요." : null}
      footer={
        <>
          계정이 없으면{" "}
          <Link to="/register" className="text-foreground underline underline-offset-4">
            회원가입
          </Link>
        </>
      }
    >
      {(csrf) => (
        <>
          <Field id="username" name="username" label="아이디" autoComplete="username" autoFocus />
          <PasswordField
            id="password"
            name="password"
            label="비밀번호"
            autoComplete="current-password"
            aside={
              // 메일을 보낼 수 없는 환경이면 재설정도 할 수 없다
              csrf?.emailVerification && (
                <Link
                  to="/password-reset"
                  className="text-sm text-muted-foreground underline underline-offset-4"
                >
                  비밀번호 찾기
                </Link>
              )
            }
          />
        </>
      )}
    </AuthForm>
  );
}
