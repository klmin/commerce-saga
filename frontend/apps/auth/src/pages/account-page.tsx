import { Brand } from "@commerce/ui/brand";
import { Button } from "@commerce/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@commerce/ui/card";
import { useDocumentTitle } from "@commerce/ui/page";
import { type ReactNode, useCallback, useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router";

import {
  type Account,
  AccountError,
  changeNickname,
  loadAccount,
  registerEmail,
  startLink,
  unlink,
} from "@/lib/account";
import { type CsrfToken, fetchCsrfOnce } from "@/lib/csrf";
import { NotSignedInError } from "@/lib/devices";
import { sendAccountCode } from "@/lib/email-code";
import { linkError } from "@/lib/messages";
import { providerName } from "@/lib/social-providers";

import { EmailCodeFields } from "./email-code-fields";
import { Field } from "./fields";

type State =
  | { status: "loading" }
  | { status: "ready"; account: Account; csrf: CsrfToken }
  | { status: "error"; message: string };

type Section = "nickname" | "email" | "login";
/** 마지막으로 한 일의 결과. 그 일을 한 칸에만 보인다 */
type Outcome = { section: Section; ok: boolean; message: string };

/** 페이지 이동 (화면 밖 주소). 렌더마다 새로 만들지 않게 밖에 둔다 */
const navigate = (url: string) => window.location.assign(url);

const date = new Intl.DateTimeFormat("ko-KR", { dateStyle: "medium" });

const messageOf = (e: unknown) => (e instanceof Error ? e.message : "처리하지 못했습니다.");

/**
 * 내 계정 (ADR 0044 5절): 닉네임, 이메일 등록, 소셜 로그인 연결·해제. 로그인하지 않았으면 로그인을 거쳐 돌아온다.
 * 연결은 회사 로그인 화면을 거쳐 my-account?linked=·?error= 로 돌아온다
 */
export function AccountPage({
  goTo = navigate,
}: {
  /** 화면 이동 (테스트에서 바꾼다) */
  goTo?: (url: string) => void;
}) {
  useDocumentTitle("내 계정");
  const [params, setParams] = useSearchParams();
  const [state, setState] = useState<State>({ status: "loading" });
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(() => returned(params));
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion((v) => v + 1), []);

  useEffect(() => {
    let active = true;
    // 하나씩 부른다: 세션이 없는 브라우저면 csrf 가 세션을 새로 만든다
    loadAccount()
      .then(async (account) => ({ account, csrf: await fetchCsrfOnce() }))
      .then(
        (loaded) => active && setState({ status: "ready", ...loaded }),
        (e: unknown) => {
          if (!active) return;
          if (e instanceof NotSignedInError) {
            goTo("account/login");
            return;
          }
          setState({ status: "error", message: messageOf(e) });
        },
      );
    return () => {
      active = false;
    };
  }, [version, goTo]);

  // 회사 로그인 화면에서 뒤로 가기로 오면 브라우저가 떠날 때의 화면(버튼을 잠근 채)을 그대로 되살린다
  useEffect(() => {
    const restored = (event: PageTransitionEvent) => {
      if (event.persisted) {
        setBusy(false);
        reload();
      }
    };
    window.addEventListener("pageshow", restored);
    return () => window.removeEventListener("pageshow", restored);
  }, [reload]);

  /** 바꾸고 다시 읽는다. done 이 없으면 화면을 떠나는 중이라 버튼을 잠근 채 둔다 */
  async function run(section: Section, action: () => Promise<void>, done?: string) {
    setBusy(true);
    setOutcome(null);
    // 새로고침해도 지난 결과가 다시 보이지 않게
    setParams({}, { replace: true });
    try {
      await action();
      if (!done) {
        return;
      }
      setOutcome({ section, ok: true, message: done });
      reload();
    } catch (e) {
      if (e instanceof NotSignedInError) {
        goTo("account/login");
        return;
      }
      setOutcome({ section, ok: false, message: messageOf(e) });
      if (e instanceof AccountError && e.stale) {
        reload();
      }
    }
    setBusy(false);
  }

  const note = (section: Section) =>
    outcome?.section === section && (
      <p
        role={outcome.ok ? "status" : "alert"}
        className={outcome.ok ? "text-sm text-muted-foreground" : "text-sm text-destructive"}
      >
        {outcome.message}
      </p>
    );

  return (
    <div className="flex min-h-svh flex-1 flex-col bg-muted/30">
      <main className="mx-auto flex w-full max-w-xl flex-1 flex-col gap-6 px-4 py-8">
        <Brand label="계정" labelClassName="bg-primary/10 text-primary" />
        <h1 className="text-xl font-semibold">내 계정</h1>
        {state.status === "loading" && (
          <p className="text-sm text-muted-foreground">불러오는 중…</p>
        )}
        {state.status === "error" && (
          <div role="alert" className="flex flex-col items-start gap-2 text-sm">
            <p className="text-destructive">{state.message}</p>
            <button
              type="button"
              className="underline underline-offset-4"
              onClick={() => {
                setState({ status: "loading" });
                reload();
              }}
            >
              다시 시도
            </button>
          </div>
        )}
        {state.status === "ready" && (
          <>
            <Panel title="닉네임">
              <form
                className="flex flex-col gap-3"
                onSubmit={(event) => {
                  event.preventDefault();
                  const nickname = String(new FormData(event.currentTarget).get("nickname") ?? "");
                  void run(
                    "nickname",
                    async () => {
                      await changeNickname(state.csrf, nickname);
                    },
                    "닉네임을 바꿨습니다.",
                  );
                }}
              >
                <Field
                  // 저장하면 서버가 다듬은 값으로 다시 채운다
                  key={state.account.nickname}
                  id="nickname"
                  name="nickname"
                  label="화면에 보일 이름"
                  autoComplete="nickname"
                  defaultValue={state.account.nickname}
                  minLength={2}
                  maxLength={20}
                  hint="한글·영문·숫자·밑줄(_) 2~20자, 띄어쓰기 없이. 다른 회원과 같아도 됩니다."
                  action={
                    <Button type="submit" variant="outline" className="shrink-0" disabled={busy}>
                      저장
                    </Button>
                  }
                />
                {note("nickname")}
              </form>
            </Panel>
            {(state.account.email || state.csrf.emailVerification) && (
              <Panel title="이메일">
                {state.account.email ? (
                  <p className="text-sm">{state.account.email}</p>
                ) : (
                  <form
                    className="flex flex-col gap-4"
                    onSubmit={(event) => {
                      event.preventDefault();
                      const data = new FormData(event.currentTarget);
                      const text = (name: string) => String(data.get(name) ?? "");
                      void run(
                        "email",
                        () =>
                          registerEmail(state.csrf, {
                            email: text("email"),
                            emailCode: text("emailCode"),
                          }),
                        "이메일을 등록했습니다.",
                      );
                    }}
                  >
                    <p className="text-sm break-keep text-muted-foreground">
                      등록한 이메일이 없습니다. 등록하면 비밀번호를 잊었을 때 재설정할 수 있습니다.
                    </p>
                    <EmailCodeFields
                      sendCode={(email) => sendAccountCode(state.csrf, email)}
                      onSent={() => setOutcome(null)}
                    />
                    <Button type="submit" className="self-start" disabled={busy}>
                      이메일 등록
                    </Button>
                  </form>
                )}
                {note("email")}
              </Panel>
            )}
            <Panel title="로그인 수단">
              <LoginMethods
                account={state.account}
                providers={state.csrf.socialProviders}
                busy={busy}
                onLink={(provider) =>
                  void run("login", async () => {
                    await startLink(state.csrf, provider);
                    goTo(`social/authorization/${provider}`);
                  })
                }
                onUnlink={(provider) =>
                  void run(
                    "login",
                    () => unlink(state.csrf, provider),
                    `${providerName(provider)} 로그인을 해제했습니다.`,
                  )
                }
              />
              {note("login")}
            </Panel>
            <Link to="/devices" className="text-sm underline underline-offset-4">
              로그인 기기 보기
            </Link>
          </>
        )}
      </main>
    </div>
  );
}

/** 회사 로그인 화면에서 연결을 마치고(또는 못 하고) 돌아왔다 */
function returned(params: URLSearchParams): Outcome | null {
  const linked = params.get("linked");
  if (linked) {
    return {
      section: "login",
      ok: true,
      message: `${providerName(linked)} 로그인을 연결했습니다.`,
    };
  }
  const error = linkError(params.get("error"));
  return error ? { section: "login", ok: false, message: error } : null;
}

function Panel({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle>
          <h2 className="text-base">{title}</h2>
        </CardTitle>
      </CardHeader>
      <CardContent className="flex flex-col gap-3">{children}</CardContent>
    </Card>
  );
}

/** 아이디와 소셜 회사들. 끈 회사는 이미 연결했을 때만 보인다(해제할 수 있게) */
function LoginMethods({
  account,
  providers,
  busy,
  onLink,
  onUnlink,
}: {
  account: Account;
  providers: string[];
  busy: boolean;
  onLink: (provider: string) => void;
  onUnlink: (provider: string) => void;
}) {
  const linked = new Map(account.identities.map((i) => [i.provider, i.linkedAt]));
  const shown = [...new Set([...providers, ...linked.keys()])];
  const last = !account.loginId && linked.size === 1;
  return (
    <>
      <ul aria-label="로그인 수단" className="flex flex-col divide-y text-sm">
        {account.loginId && (
          <li className="flex items-center justify-between gap-4 py-2">
            <span>아이디·비밀번호</span>
            <span className="text-muted-foreground">{account.loginId}</span>
          </li>
        )}
        {shown.map((provider) => {
          const name = providerName(provider);
          const linkedAt = linked.get(provider);
          return (
            <li key={provider} className="flex items-center justify-between gap-4 py-2">
              <span>
                {name}
                {linkedAt && (
                  <span className="ml-2 text-xs text-muted-foreground">
                    {date.format(new Date(linkedAt))} 연결
                  </span>
                )}
              </span>
              <Button
                type="button"
                variant="outline"
                size="sm"
                aria-label={`${name} ${linkedAt ? "해제" : "연결"}`}
                disabled={busy || (linkedAt !== undefined && last)}
                onClick={() => (linkedAt ? onUnlink(provider) : onLink(provider))}
              >
                {linkedAt ? "해제" : "연결"}
              </Button>
            </li>
          );
        })}
      </ul>
      {last && (
        <p className="text-xs text-muted-foreground">
          하나뿐인 로그인 수단은 해제할 수 없습니다. 다른 소셜 계정을 먼저 연결해 주세요.
        </p>
      )}
    </>
  );
}
