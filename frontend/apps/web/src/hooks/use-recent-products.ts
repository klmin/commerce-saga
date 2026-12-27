import { useMe } from "@commerce/bff/session";
import { useEffect, useMemo, useSyncExternalStore } from "react";

import type { ProductId } from "@/lib/products";
import {
  readRecent,
  recentIds,
  recordRecent,
  subscribeRecent,
  type Viewer,
} from "@/lib/recent-products";

/** 로그인 확인에 실패했으면 undefined: 누구의 목록인지 몰라 보이지도 남기지도 않는다 */
function useViewer(): Viewer | undefined {
  const me = useMe();
  return me.data === null ? null : me.data?.userId;
}

export function useRecentProducts(): ProductId[] {
  const viewer = useViewer();
  const raw = useSyncExternalStore(subscribeRecent, readRecent);
  return useMemo(() => (viewer === undefined ? [] : recentIds(raw, viewer)), [raw, viewer]);
}

/** 상품을 읽은 뒤(없는 상품이 아닐 때) 본 것으로 남긴다 */
export function useRecordRecent(id: ProductId | undefined): void {
  const viewer = useViewer();
  useEffect(() => {
    if (id && viewer !== undefined) {
      recordRecent(id, viewer);
    }
  }, [id, viewer]);
}
