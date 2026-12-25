import { useQueries } from "@tanstack/react-query";

import { type Rating, ratingsOf } from "@/api/reviews";
import type { ProductId } from "@/lib/products";

/** 목록 한 쪽(24개)씩 읽는다: "더 보기"로 늘어도 앞쪽은 다시 읽지 않는다 */
const CHUNK = 24;

/** 상품 id → 평점. 평가가 없거나 못 읽은 상품은 없다: 목록은 평점 없이도 그대로 보인다 */
export function useRatings(ids: readonly ProductId[]): ReadonlyMap<ProductId, Rating> {
  const chunks = Array.from({ length: Math.ceil(ids.length / CHUNK) }, (_, i) =>
    ids.slice(i * CHUNK, (i + 1) * CHUNK),
  );
  const results = useQueries({
    queries: chunks.map((chunk) => ({
      queryKey: ["ratings", chunk],
      queryFn: () => ratingsOf(chunk),
    })),
  });
  return new Map(results.flatMap((r) => r.data ?? []).map((r) => [r.productId, r]));
}
