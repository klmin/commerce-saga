/** 라우터 basename: <base href> 의 경로 (호스트 방식·로컬 "/", 경로 방식 "/auth", 설계 문서 7-4) */
export function routerBasename(baseUri: string = document.baseURI): string {
  const path = new URL(baseUri).pathname.replace(/\/+$/, "");
  return path === "" ? "/" : path;
}

/** 화면 밖으로 이동 (기록을 남기지 않아 뒤로 가기로 끝난 로그인·가입 화면에 돌아오지 않는다) */
export const leave = (url: string) => window.location.replace(url);
