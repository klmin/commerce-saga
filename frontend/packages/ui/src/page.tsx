import { Card, CardContent, CardHeader, CardTitle } from "./card";
import { type ReactNode, useEffect } from "react";

/** index.html 의 제목 (앱 이름) */
const SITE_TITLE = document.title;

/** 탭 제목 "장바구니 · Orderly". 화면을 떠나면 앱 이름으로 되돌린다 */
export function useDocumentTitle(title: string | undefined) {
  useEffect(() => {
    if (!title) {
      return;
    }
    document.title = `${title} · ${SITE_TITLE}`;
    return () => {
      document.title = SITE_TITLE;
    };
  }, [title]);
}

/**
 * 화면 한 장의 틀 (가운데 정렬된 본문). wide 면 목록·카드 그리드용으로 넓게(헤더와 같은 폭).
 * 앱 틀(헤더 등)이 main 을 따로 두지 않으므로 화면마다 main 은 이것 하나. title 은 탭 제목
 */
export function Page({
  title,
  children,
  wide = false,
}: {
  title?: string;
  children: ReactNode;
  wide?: boolean;
}) {
  useDocumentTitle(title);
  return (
    <main
      className={`mx-auto flex w-full flex-col gap-6 px-4 py-8 ${wide ? "max-w-6xl" : "max-w-3xl"}`}
    >
      {children}
    </main>
  );
}

/** 제목 있는 카드. 글자 제목은 h2 로 낸다. action 은 제목 오른쪽 */
export function Section({
  title,
  action,
  children,
}: {
  title: ReactNode;
  action?: ReactNode;
  children: ReactNode;
}) {
  return (
    <Card>
      <CardHeader
        className={action ? "flex flex-row items-center justify-between gap-4" : undefined}
      >
        <CardTitle>{typeof title === "string" ? <h2>{title}</h2> : title}</CardTitle>
        {action}
      </CardHeader>
      <CardContent className="flex flex-col gap-2">{children}</CardContent>
    </Card>
  );
}

// 우리가 만든 오류만 화면용 문구를 담는다. 나머지(연결 끊김의 "Failed to fetch", 응답 형식 오류)는 개발자용 영어다
const READABLE_ERRORS = ["ApiError", "LoginFailedError"];

function loadErrorMessage(error: unknown): string {
  return error instanceof Error && READABLE_ERRORS.includes(error.name)
    ? error.message
    : "불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.";
}

/** 불러오기 실패 (401 은 api() 가 로그인으로 보내 여기 오지 않는다) */
export function LoadError({ error, retry }: { error: unknown; retry?: () => void }) {
  return (
    <div role="alert" className="flex flex-col items-start gap-2 text-sm">
      <p className="text-destructive">{loadErrorMessage(error)}</p>
      {retry && (
        <button type="button" className="underline underline-offset-4" onClick={retry}>
          다시 시도
        </button>
      )}
    </div>
  );
}
