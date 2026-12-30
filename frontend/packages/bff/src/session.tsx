import { Button } from "@commerce/ui/button";
import { LoadError, Page } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { QueryClient, useQuery, useQueryClient } from "@tanstack/react-query";
import { type FormEvent, type ReactNode, useEffect, useState } from "react";

import {
  ApiError,
  isSessionStoreUnavailable,
  loginFailed,
  LoginFailedError,
  startLogin,
  xsrfToken,
} from "./api";
import { basePath } from "./base";
import { getMe, type Me } from "./me";

/** 세션 저장소가 멈춘 503 을 다시 시도하는 간격 (Gateway 의 Retry-After) */
export const SESSION_STORE_RETRY_MS = 5_000;

/** 화면들의 TanStack Query 기본값 */
export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        // 4xx·로그인 실패는 다시 해도 같다. 5xx·네트워크 오류만 한 번 더.
        // 세션 저장소(Redis)가 잠시 멈춘 503 은 재시작(몇 초)을 기다려 Retry-After(5초) 간격으로 세 번까지 (ADR 0036)
        retry: (count, error) =>
          count < (isSessionStoreUnavailable(error) ? 3 : 1) &&
          !(error instanceof LoginFailedError) &&
          !(error instanceof ApiError && error.status >= 400 && error.status < 500),
        retryDelay: (count, error) =>
          isSessionStoreUnavailable(error)
            ? SESSION_STORE_RETRY_MS
            : Math.min(1000 * 2 ** count, 30_000),
        refetchOnWindowFocus: false,
      },
    },
  });
}

/**
 * 지금 로그인한 사용자 (Gateway /api/me). 로그인하지 않았으면 null 이고, 로그인을 시작할지는 화면이 정한다(SessionReady).
 * 실패한 조회를 화면 조각이 마운트될 때마다 다시 하지 않는다(retryOnMount: false): 다시 하면 데이터가 없어 pending 으로 돌아가
 * SessionReady 가 화면을 지웠다 다시 그리는 반복이 생기고, 오류 안내도 자리를 잡지 못한다. 다시 시도는 SessionGate 의 버튼(refetch)으로
 */
export function useMe() {
  return useQuery({
    queryKey: ["me"],
    queryFn: getMe,
    staleTime: 5 * 60_000,
    retryOnMount: false,
  });
}

/** 로그인한 것이 확인됐는지. 로그인하지 않았거나 확인에 실패했으면 false: 그때 내 정보를 읽으면 401 로 로그인이 시작된다 */
export function useSignedIn(): boolean {
  return Boolean(useMe().data);
}

/**
 * 세션을 확인하기 전(/api/me 응답 전)에는 아무것도 그리지 않는다. 로그인하지 않았으면 guest 화면은 그대로 그리고,
 * 아니면 화면 틀(헤더·스켈레톤·푸터)을 보이지 않고 바로 로그인으로 보낸다.
 * 확인이 끝나면(성공·실패 모두) children 을 그리고, 실패 안내는 안쪽 SessionGate 가 맡는다.
 * 헤더처럼 세션 확인 전에 API 를 부르는 부분도 이 안에 둬야 401 로 로그인이 두 번 시작되지 않는다
 */
export function SessionReady({
  children,
  guest = false,
}: {
  children: ReactNode;
  /** 로그인하지 않아도 보이는 화면 */
  guest?: boolean;
}) {
  const me = useMe();
  const queries = useQueryClient();
  // 내 계정에서 닉네임을 바꾸고 뒤로 가기로 오면 브라우저가 떠날 때의 화면을 그대로 되살린다
  useEffect(() => {
    const restored = (event: PageTransitionEvent) => {
      if (event.persisted) {
        void queries.invalidateQueries({ queryKey: ["me"] });
      }
    };
    window.addEventListener("pageshow", restored);
    return () => window.removeEventListener("pageshow", restored);
  }, [queries]);
  // 한 번 확인이 끝나면 계속 그린다: 다시 조회(다시 시도 등)로 pending 이 되어도 화면을 지우지 않고 안쪽 SessionGate 가 로딩을 보인다
  const [settled, setSettled] = useState(false);
  if (!me.isPending && !settled) {
    setSettled(true);
  }
  if (me.data === null && !guest) {
    return <LoginRedirect />;
  }
  return settled || !me.isPending ? children : null;
}

/**
 * 이 주소로 돌아오게 로그인을 시작한다. 기록을 남기지 않아, 로그인 화면에서 뒤로 가면 보던 화면으로 돌아간다.
 * 로그인이 실패해 돌아왔으면(?login_error) 자동으로 다시 가지 않는다
 */
function LoginRedirect() {
  const failed = loginFailed();
  useEffect(() => {
    if (!failed) {
      void startLogin(false, { replace: true });
    }
  }, [failed]);
  return failed ? <LoginFailed /> : null;
}

/** 로그인이 실패해 돌아왔다는 안내와 "다시 로그인" */
export function LoginFailed() {
  return (
    <Page>
      <div role="alert" className="flex flex-col items-start gap-3">
        <p className="text-sm text-destructive">{new LoginFailedError().message}</p>
        <Button type="button" onClick={() => void startLogin(true)}>
          다시 로그인
        </Button>
      </div>
    </Page>
  );
}

/**
 * 로그인해야 보이는 화면. SessionReady 안에 둔다(로그인하지 않았으면 거기서 로그인으로 보낸다).
 * allow 가 false 면(예: 관리자 화면에 관리자가 아닌 사용자) denied 를 그린다. 권한 검사는 Gateway·서비스가 토큰으로 한다
 */
export function SessionGate({
  children,
  allow = () => true,
  denied,
}: {
  children: ReactNode;
  allow?: (me: Me) => boolean;
  denied?: ReactNode;
}) {
  const me = useMe();
  if (me.data) {
    return allow(me.data) ? children : denied;
  }
  if (me.isError) {
    return (
      <Page>
        <LoadError error={me.error} retry={() => me.refetch()} />
      </Page>
    );
  }
  return (
    <Page>
      <ListSkeleton />
    </Page>
  );
}

/**
 * 로그아웃: Gateway 에 폼 POST(/logout, 루트 절대 경로). Gateway 가 BFF 세션을 지우고 SAS OIDC 로그아웃(SSO 전체)을 거쳐
 * return_to(이 화면의 홈)로 돌려보낸다 (설계 문서 7-3). CSRF 토큰은 쿠키 XSRF-TOKEN 을 제출할 때 읽어 넣는다
 */
export function LogoutForm({ label = "로그아웃" }: { label?: string }) {
  function onSubmit(event: FormEvent<HTMLFormElement>) {
    const input = event.currentTarget.elements.namedItem("_csrf");
    if (input instanceof HTMLInputElement) {
      input.value = xsrfToken() ?? "";
    }
  }
  return (
    <form method="post" action="/logout" onSubmit={onSubmit}>
      <input type="hidden" name="_csrf" defaultValue="" />
      <input type="hidden" name="return_to" value={basePath()} />
      <Button type="submit" variant="outline" size="sm">
        {label}
      </Button>
    </form>
  );
}
