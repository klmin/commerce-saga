import { useLocation } from "react-router";

/** 상품 링크에 실어 보내는, 떠나온 홈 목록의 검색 조건("?q=..."). "← 상품 목록"이 그 조건으로 돌아간다 */
type ListOrigin = { listSearch: string };

function isListOrigin(state: unknown): state is ListOrigin {
  return (
    typeof state === "object" &&
    state !== null &&
    "listSearch" in state &&
    typeof state.listSearch === "string"
  );
}

/** 홈에서는 지금 조건, 상품에서 다른 상품으로 넘어갈 때는 처음 떠나온 조건. 다른 화면에서 왔으면 없다 */
export function useListOrigin(): ListOrigin | undefined {
  const location = useLocation();
  const state: unknown = location.state;
  if (location.pathname === "/") {
    return { listSearch: location.search };
  }
  return isListOrigin(state) ? state : undefined;
}
