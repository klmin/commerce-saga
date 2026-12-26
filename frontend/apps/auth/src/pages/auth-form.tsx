import { Brand } from "@commerce/ui/brand";
import { Button } from "@commerce/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@commerce/ui/card";
import { useDocumentTitle } from "@commerce/ui/page";
import type { ReactNode } from "react";

import { type CsrfToken, useCsrf } from "@/lib/csrf";

import { LegalLinks } from "./legal-links";
import { SocialButtons } from "./social-buttons";

/**
 * 계정 화면의 폼. action 이 있으면 auth-service 로 그대로 보낸다 (설계 문서 4절). fetch 가 아니라 브라우저의 폼 POST 다: auth-service 가 주는 302
 * (저장된 인가 요청 → 인가 코드 → 화면)를 브라우저가 화면 이동으로 따라가야 로그인이 이어진다.
 * action 은 앞 `/` 없는 상대 경로라 `<base href>` 기준으로 맞는다(경로 방식이면 /auth/login). CSRF 토큰을 받기 전에는 보내지 않는다.
 * action 이 없으면 onSubmit 이 fetch 로 보낸다(화면 이동이 필요 없는 비밀번호 재설정)
 */
export function AuthForm({
  title,
  action,
  submitLabel,
  error,
  notice,
  busy = false,
  social = false,
  children,
  onSubmit,
  footer,
}: {
  title: string;
  action?: "login" | "signup";
  /** 함수가 null 을 주면 보내는 버튼이 없다 */
  submitLabel: string | ((csrf: CsrfToken | null) => string | null);
  error: string | null;
  /** 오류가 아닌 안내 (비밀번호를 바꾼 뒤 등) */
  notice?: string | null;
  busy?: boolean;
  /** 폼 아래에 소셜 로그인 버튼을 보인다 (켜진 회사가 있을 때) */
  social?: boolean;
  /** 함수면 CSRF 응답을 받아 그린다 (받기 전에는 null) */
  children: ReactNode | ((csrf: CsrfToken | null) => ReactNode);
  onSubmit?: (form: HTMLFormElement, csrf: CsrfToken) => void;
  footer: ReactNode;
}) {
  useDocumentTitle(title);
  const csrf = useCsrf();
  const token = csrf.status === "ready" ? csrf.csrf : null;
  const submit = typeof submitLabel === "function" ? submitLabel(token) : submitLabel;
  return (
    // 사용자(남색)·관리자(주황) 화면과 구분되는 보라 계정 화면. 넓은 화면은 왼쪽에 안내 패널, 좁으면 폼만
    <div className="flex min-h-svh flex-1">
      <AuthAside />
      <div className="flex flex-1 flex-col bg-muted/30">
        <main className="mx-auto flex w-full max-w-sm flex-1 flex-col justify-center gap-6 px-4 py-8">
          <div className="flex justify-center lg:hidden">
            <Brand label="계정" labelClassName="bg-primary/10 text-primary" />
          </div>
          <Card className="shadow-sm">
            <CardHeader>
              <CardTitle>
                <h1 className="text-xl">{title}</h1>
              </CardTitle>
            </CardHeader>
            <CardContent className="flex flex-col gap-4">
              {notice && (
                <p role="status" className="text-sm text-muted-foreground">
                  {notice}
                </p>
              )}
              {error && (
                <p role="alert" className="text-sm text-destructive">
                  {error}
                </p>
              )}
              {csrf.status === "error" && (
                <div role="alert" className="flex flex-col items-start gap-2 text-sm">
                  <p className="text-destructive">
                    {csrf.unavailable
                      ? "로그인 정보를 잠시 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."
                      : "로그인 서버에 연결하지 못했습니다."}
                  </p>
                  <button
                    type="button"
                    className="underline underline-offset-4"
                    onClick={csrf.retry}
                  >
                    다시 시도
                  </button>
                </div>
              )}
              <form
                method="post"
                action={action}
                className="flex flex-col gap-4"
                onSubmit={(event) => {
                  if (!action) {
                    event.preventDefault();
                  }
                  if (token) {
                    onSubmit?.(event.currentTarget, token);
                  }
                }}
              >
                {csrf.status === "ready" && (
                  <input type="hidden" name={csrf.csrf.parameterName} value={csrf.csrf.token} />
                )}
                {typeof children === "function" ? children(token) : children}
                {submit !== null && (
                  <Button type="submit" disabled={csrf.status !== "ready" || busy}>
                    {submit}
                  </Button>
                )}
              </form>
              {social && token && <SocialButtons providers={token.socialProviders} />}
              <div className="text-sm text-muted-foreground">{footer}</div>
            </CardContent>
          </Card>
          <div className="flex justify-center text-xs text-muted-foreground">
            <LegalLinks />
          </div>
        </main>
      </div>
    </div>
  );
}

const ASIDE_POINTS = [
  "한 번 로그인하면 쇼핑 화면과 관리자 화면이 함께 열립니다",
  "어느 기기에서 로그인했는지 보고, 기기별로 로그아웃할 수 있습니다",
  "비밀번호를 여러 번 틀리면 잠시 잠깁니다",
] as const;

/** 넓은 화면의 왼쪽 안내 패널 (장식). 좁은 화면에서는 숨기고 폼 위 로고만 */
function AuthAside() {
  return (
    <aside className="relative hidden w-[44%] max-w-xl flex-col justify-between overflow-hidden bg-gradient-to-br from-violet-700 via-violet-600 to-indigo-700 p-10 text-white lg:flex">
      <span className="flex items-center gap-2 text-lg font-bold tracking-tight">
        <span
          aria-hidden="true"
          className="flex size-7 items-center justify-center rounded-md bg-white text-sm text-violet-700"
        >
          O
        </span>
        Orderly
        <span className="rounded-full bg-white/15 px-2 py-0.5 text-xs font-medium">계정</span>
      </span>
      <div className="flex flex-col gap-6">
        <p className="text-3xl leading-tight font-semibold">
          하나의 계정으로
          <br />
          쇼핑과 관리를.
        </p>
        <ul className="flex flex-col gap-3 text-sm text-violet-100">
          {ASIDE_POINTS.map((point) => (
            <li key={point} className="flex gap-2">
              <span aria-hidden="true">✓</span>
              {point}
            </li>
          ))}
        </ul>
      </div>
      <p className="text-xs text-violet-200">Orderly 계정</p>
      {/* 장식용 원 */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute -right-24 -bottom-24 size-80 rounded-full bg-white/10"
      />
    </aside>
  );
}
