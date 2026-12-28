import { won } from "@/lib/products";

/**
 * 상품 검색 조건 (홈 화면 검색 폼 ↔ URL ↔ search-service, ADR 0010).
 * URL 의 값은 사용자가 고칠 수 있어 여기서 걸러낸다: 잘못된 숫자·정렬은 없는 것으로 본다(서버도 다시 검사한다)
 */
export const SORTS = {
  relevance: "관련도순",
  sales: "판매순",
  "price-asc": "낮은 가격순",
  "price-desc": "높은 가격순",
  newest: "최신순",
  rating: "별점순",
  reviews: "리뷰 많은 순",
} as const;

export type SearchSort = keyof typeof SORTS;

export type SearchCriteria = {
  q?: string;
  /** 카테고리 코드 (ADR 0021, 헤더 카테고리 메뉴) */
  category?: string;
  minPrice?: number;
  maxPrice?: number;
  sort: SearchSort;
  /** 품절 제외 (ADR 0025). 검색이 재고 정보가 없는 상품도 품절로 본다 */
  inStockOnly?: boolean;
};

type RawParams = Record<string, string | string[] | undefined>;

const MAX_KEYWORD = 100;
/** product-service CategoryCode 모양. 다른 값은 없는 것으로 본다 (서버도 400) */
const CATEGORY_CODE = /^[a-z][a-z0-9-]{0,29}$/;

function first(value: string | string[] | undefined): string | undefined {
  const v = Array.isArray(value) ? value[0] : value;
  const trimmed = v?.trim();
  return trimmed ? trimmed : undefined;
}

function price(value: string | string[] | undefined): number | undefined {
  const v = first(value);
  if (v === undefined || !/^\d{1,9}$/.test(v)) {
    return undefined;
  }
  return Number(v);
}

/** 검색 조건이 하나도 없으면 null (그때는 전체 목록) */
export function parseSearch(raw: RawParams): SearchCriteria | null {
  const q = first(raw.q)?.slice(0, MAX_KEYWORD);
  const c = first(raw.category);
  const category = c !== undefined && CATEGORY_CODE.test(c) ? c : undefined;
  let minPrice = price(raw.minPrice);
  let maxPrice = price(raw.maxPrice);
  if (minPrice !== undefined && maxPrice !== undefined && minPrice > maxPrice) {
    [minPrice, maxPrice] = [maxPrice, minPrice];
  }
  const s = first(raw.sort);
  const sort: SearchSort = s !== undefined && s in SORTS ? (s as SearchSort) : "relevance";
  const inStockOnly = first(raw.inStockOnly) === "true" ? true : undefined;
  if (
    q === undefined &&
    category === undefined &&
    minPrice === undefined &&
    maxPrice === undefined &&
    sort === "relevance" &&
    inStockOnly === undefined
  ) {
    return null;
  }
  return { q, category, minPrice, maxPrice, sort, inStockOnly };
}

/**
 * search-service 쿼리 문자열 (판매 중인 상품만). 조건이 없으면(null) 전체 목록을 관련도순(= id 순)으로
 * (첫 목록도 검색으로 읽어 품절을 함께 받는다, ADR 0025). cursor 는 앞 쪽 응답의 nextCursor (ADR 0060)
 */
export function searchQuery(c: SearchCriteria | null, size: number, cursor?: string): string {
  const params = new URLSearchParams();
  if (c?.q) params.set("q", c.q);
  if (c?.category) params.set("category", c.category);
  if (c?.minPrice !== undefined) params.set("minPrice", String(c.minPrice));
  if (c?.maxPrice !== undefined) params.set("maxPrice", String(c.maxPrice));
  if (c?.inStockOnly) params.set("inStockOnly", "true");
  params.set("sort", c?.sort ?? "relevance");
  params.set("size", String(size));
  if (cursor) params.set("cursor", cursor);
  return params.toString();
}

/**
 * 헤더 검색창 → 홈 URL. 검색어만 새로 정하고 지금 고른 카테고리는 유지한다(카테고리 안에서 검색).
 * 가격 범위·정렬은 새 검색이라 비운다. 검색어가 비면 카테고리만(없으면 전체)
 */
export function headerSearchUrl(q: string, current: URLSearchParams): string {
  const next = new URLSearchParams();
  const keyword = q.trim().slice(0, MAX_KEYWORD);
  if (keyword) next.set("q", keyword);
  const category = first(current.get("category") ?? undefined);
  if (category !== undefined && CATEGORY_CODE.test(category)) next.set("category", category);
  const query = next.toString();
  return query ? `/?${query}` : "/";
}

/** 카테고리 메뉴 → 홈 URL. 검색어는 유지(검색 결과를 카테고리로 좁힘), 가격·정렬은 비운다. code 가 없으면 전체 */
export function categoryUrl(code: string | undefined, current: URLSearchParams): string {
  const next = new URLSearchParams();
  const q = first(current.get("q") ?? undefined)?.slice(0, MAX_KEYWORD);
  if (q) next.set("q", q);
  if (code) next.set("category", code);
  const query = next.toString();
  return query ? `/?${query}` : "/";
}

/** 바로 고르는 가격대. 직접 쓴 범위와 같은 조건(minPrice·maxPrice)이다 */
export const PRICE_RANGES: readonly PriceRange[] = [
  { maxPrice: 10_000 },
  { minPrice: 10_000, maxPrice: 30_000 },
  { minPrice: 30_000, maxPrice: 50_000 },
  { minPrice: 50_000 },
];

export type PriceRange = Pick<SearchCriteria, "minPrice" | "maxPrice">;

/** 예: "10,000원 이하", "10,000원 ~ 30,000원". 범위가 없으면 undefined */
export function priceRangeLabel({ minPrice, maxPrice }: PriceRange): string | undefined {
  if (minPrice !== undefined && maxPrice !== undefined) {
    return `${won(minPrice)} ~ ${won(maxPrice)}`;
  }
  if (minPrice !== undefined) {
    return `${won(minPrice)} 이상`;
  }
  return maxPrice === undefined ? undefined : `${won(maxPrice)} 이하`;
}

export type FilterName = "q" | "minPrice" | "maxPrice" | "sort" | "inStockOnly";
export type FilterChanges = Partial<Record<FilterName, string | undefined>>;

/** 준 조건만 바꾼다(값이 없으면 뺀다). 카테고리와 다른 조건은 그대로 둔다 */
export function withFilters(current: URLSearchParams, changes: FilterChanges): URLSearchParams {
  const next = new URLSearchParams(current);
  // 거꾸로 쓴 가격 범위는 화면에 바로잡아 보이므로(parseSearch) URL 도 맞춘 뒤 바꾼다
  const [min, max] = [next.get("minPrice"), next.get("maxPrice")];
  if (min && max && Number(min) > Number(max)) {
    next.set("minPrice", max);
    next.set("maxPrice", min);
  }
  for (const [name, value] of Object.entries(changes)) {
    if (value) {
      next.set(name, value);
    } else {
      next.delete(name);
    }
  }
  return next;
}
