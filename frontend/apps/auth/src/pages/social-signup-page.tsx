import { Button } from "@commerce/ui/button";
import { useEffect, useState } from "react";
import { Link } from "react-router";

import type { CsrfToken } from "@/lib/csrf";
import { sendSocialCode } from "@/lib/email-code";
import { providerName } from "@/lib/social-providers";
import {
  linkSocial,
  loadPending,
  type PendingSocial,
  signUpSocial,
  type SocialError,
  type SocialResult,
  verifyEmail,
} from "@/lib/social-signup";

import { AuthForm } from "./auth-form";
import { EmailCodeFields } from "./email-code-fields";
import { Field } from "./fields";

/** 화면 밖으로 이동. 뒤로 가기로 끝난 가입 화면에 돌아오지 않는다 */
const leave = (url: string) => window.location.replace(url);

type Step = "loading" | "expired" | "email" | "join" | "link";

/**
 * 소셜 첫 로그인의 가입 마무리 (ADR 0044 4절): 이메일을 코드로 인증한 뒤 닉네임을 정해 가입하거나,
 * 이미 가입된 이메일이면 그 계정에 연결한다. 어느 단계인지는 서버(세션)가 알려 주므로 새로고침해도 이어진다
 */
export function SocialSignUpPage({
  goTo = leave,
}: {
  /** 화면 이동 (테스트에서 바꾼다) */
  goTo?: (url: string) => void;
}) {
  const [pending, setPending] = useState<PendingSocial | null>(null);
  const [expired, setExpired] = useState(false);
  const [error, setError] = useState<SocialError | null>(null);
  const [busy, setBusy] = useState(false);

  /** 성공하면 값을 준다. 단계가 바뀌었거나 시간이 지났으면 화면을 맞춘다 */
  async function settle<T>(result: SocialResult<T>): Promise<T | null> {
    if (result.ok) {
      setError(null);
      return result.value;
    }
    if (result.reason === "expired") {
      setExpired(true);
    } else if (result.reason === "conflict") {
      const latest = await loadPending();
      if (latest.ok) {
        setPending(latest.value);
      } else {
        setExpired(latest.reason === "expired");
      }
    }
    setError(result.error);
    return null;
  }

  useEffect(() => {
    let active = true;
    void loadPending().then((result) => {
      if (!active) {
        return;
      }
      if (result.ok) {
        setPending(result.value);
      } else {
        setExpired(true);
        setError(result.error);
      }
    });
    return () => {
      active = false;
    };
  }, []);

  const step: Step = expired
    ? "expired"
    : pending === null
      ? "loading"
      : !pending.verified
        ? "email"
        : pending.registered
          ? "link"
          : "join";

  async function submit(form: HTMLFormElement, csrf: CsrfToken) {
    const data = new FormData(form);
    const text = (name: string) => String(data.get(name) ?? "");
    setBusy(true);
    if (step === "email") {
      const next = await settle(
        await verifyEmail(csrf, { email: text("email"), emailCode: text("emailCode") }),
      );
      if (next) {
        setPending(next);
      }
    } else {
      const signedIn = await settle(
        step === "link" ? await linkSocial(csrf) : await signUpSocial(csrf, text("nickname")),
      );
      if (signedIn) {
        goTo(signedIn.redirectTo);
        return; // 화면을 떠나는 동안 버튼을 다시 누르지 못하게 둔다
      }
    }
    setBusy(false);
  }

  const provider = providerName(pending?.provider ?? "");
  const labels: Record<Step, string | null> = {
    loading: null,
    expired: null,
    email: "이메일 확인",
    join: "가입하고 로그인",
    link: "연결하고 로그인",
  };
  return (
    <AuthForm
      title={step === "link" ? "기존 계정에 연결" : "가입 마무리"}
      submitLabel={() => labels[step]}
      busy={busy}
      error={error && !error.field ? error.message : null}
      onSubmit={(form, csrf) => void submit(form, csrf)}
      footer={
        <Link to="/signin" className="text-foreground underline underline-offset-4">
          로그인으로 돌아가기
        </Link>
      }
    >
      {(csrf) => (
        <>
          {step === "email" && csrf && (
            <>
              <p className="text-sm break-keep text-muted-foreground">
                {provider} 계정을 확인했습니다. 사용할 이메일로 인증 코드를 보내 드립니다.
              </p>
              <EmailCodeFields
                sendCode={(email) => sendSocialCode(csrf, email)}
                defaultEmail={pending?.email ?? undefined}
                lockDefault
                codeError={error?.field === "emailCode" ? error.message : null}
                onSent={() => setError(null)}
              />
            </>
          )}
          {step === "join" && (
            <Field
              id="nickname"
              name="nickname"
              label="닉네임"
              autoComplete="nickname"
              autoFocus
              defaultValue={pending?.nickname}
              minLength={2}
              maxLength={20}
              hint="한글·영문·숫자·밑줄(_) 2~20자, 띄어쓰기 없이. 다른 회원과 같아도 됩니다."
              error={error?.field === "nickname" ? error.message : null}
            />
          )}
          {step === "link" && (
            <>
              <p className="text-sm break-keep">
                <strong>{pending?.email}</strong> 로 가입한 계정이 있습니다. {provider} 로그인을 이
                계정에 연결할까요?
              </p>
              <Button
                type="button"
                variant="outline"
                disabled={busy}
                onClick={() => {
                  setError(null);
                  setPending((p) => p && { ...p, email: null, verified: false, registered: false });
                }}
              >
                다른 이메일로 가입
              </Button>
            </>
          )}
        </>
      )}
    </AuthForm>
  );
}
