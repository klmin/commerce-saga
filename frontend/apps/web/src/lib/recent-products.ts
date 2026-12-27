import { z } from "zod";

import { isProductId, type ProductId } from "@/lib/products";

// 최근 본 상품 (ADR 0055). 이 브라우저의 localStorage 에만 두고 서버에 저장하지 않는다

const KEY = "recent-products";
const CHANGED = "recent-products-changed";
/** 남기는 상품 수. 여러 건 조회 한 번(50개)에 들어간다 */
export const MAX_RECENT = 20;

/** 회원 id, 로그인하지 않았으면 null */
export type Viewer = string | null;

const saved = z.object({ owner: z.string().nullable(), ids: z.array(z.string()) });

/** 저장된 원문. 저장소를 막은 브라우저면 없는 것으로 본다 */
export function readRecent(): string | null {
  try {
    return localStorage.getItem(KEY);
  } catch {
    return null;
  }
}

/** 최근에 본 것부터. 다른 회원이 남긴 목록은 보이지 않고, 로그인하기 전에 본 것은 로그인해도 이어진다 */
export function recentIds(raw: string | null, viewer: Viewer): ProductId[] {
  try {
    const { owner, ids } = saved.parse(JSON.parse(raw ?? ""));
    return owner === null || owner === viewer ? ids.filter(isProductId) : [];
  } catch {
    return [];
  }
}

export function recordRecent(id: ProductId, viewer: Viewer): void {
  const others = recentIds(readRecent(), viewer).filter((other) => other !== id);
  store(JSON.stringify({ owner: viewer, ids: [id, ...others].slice(0, MAX_RECENT) }));
}

export function clearRecent(): void {
  store(null);
}

function store(value: string | null): void {
  try {
    if (value === null) {
      localStorage.removeItem(KEY);
    } else {
      localStorage.setItem(KEY, value);
    }
  } catch {
    return; // 저장하지 못해도 상품은 볼 수 있어야 한다
  }
  window.dispatchEvent(new Event(CHANGED));
}

/** storage 는 다른 탭에서 바꿨을 때, CHANGED 는 이 탭에서 바꿨을 때 */
export function subscribeRecent(listener: () => void): () => void {
  window.addEventListener("storage", listener);
  window.addEventListener(CHANGED, listener);
  return () => {
    window.removeEventListener("storage", listener);
    window.removeEventListener(CHANGED, listener);
  };
}
