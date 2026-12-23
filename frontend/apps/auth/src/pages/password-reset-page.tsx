import { useState } from "react";
import { Link, useNavigate } from "react-router";

import type { CsrfToken } from "@/lib/csrf";
import { sendResetCode } from "@/lib/email-code";
import { resetPassword, type ResetError } from "@/lib/password-reset";

import { AuthForm } from "./auth-form";
import { EmailCodeFields } from "./email-code-fields";
import { NewPasswordField } from "./fields";

/**
 * 비밀번호 재설정 (ADR 0044 6절): 가입한 이메일로 코드를 받아 새 비밀번호를 정한다. 로그인 폼과 달리 fetch 로 보내
 * 틀려도 입력이 남는다. 끝나면 로그인 화면으로 가고, 앱에서 시작한 로그인이면 새 비밀번호로 이어진다
 */
export function PasswordResetPage() {
  const navigate = useNavigate();
  const [error, setError] = useState<ResetError | null>(null);
  const [saving, setSaving] = useState(false);

  async function submit(form: HTMLFormElement, csrf: CsrfToken) {
    const data = new FormData(form);
    const text = (name: string) => String(data.get(name) ?? "");
    setSaving(true);
    setError(null);
    const failed = await resetPassword(csrf, {
      email: text("email"),
      emailCode: text("emailCode"),
      newPassword: text("newPassword"),
    });
    setSaving(false);
    if (failed) {
      setError(failed);
    } else {
      void navigate("/signin?reset", { replace: true });
    }
  }

  return (
    <AuthForm
      title="비밀번호 재설정"
      submitLabel={(csrf) =>
        csrf?.emailVerification === false ? null : saving ? "바꾸는 중" : "비밀번호 바꾸기"
      }
      busy={saving}
      error={error && !error.field ? error.message : null}
      onSubmit={(form, csrf) => void submit(form, csrf)}
      footer={
        <Link to="/signin" className="text-foreground underline underline-offset-4">
          로그인으로 돌아가기
        </Link>
      }
    >
      {(csrf) =>
        csrf?.emailVerification === false ? (
          <p className="text-sm break-keep text-muted-foreground">
            지금은 이메일을 보낼 수 없어 비밀번호를 재설정할 수 없습니다.
          </p>
        ) : (
          csrf && (
            <>
              <p className="text-sm break-keep text-muted-foreground">
                가입한 이메일로 인증 코드와 아이디를 보내 드립니다. 비밀번호를 바꾸면 모든 기기에서
                로그아웃됩니다.
              </p>
              <EmailCodeFields
                sendCode={(email) => sendResetCode(csrf, email)}
                codeError={error?.field === "emailCode" ? error.message : null}
                onSent={() => setError(null)}
                autoFocus
              />
              <NewPasswordField id="newPassword" name="newPassword" label="새 비밀번호" />
            </>
          )
        )
      }
    </AuthForm>
  );
}
