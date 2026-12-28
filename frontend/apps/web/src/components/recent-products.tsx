import { Button } from "@commerce/ui/button";
import { Section } from "@commerce/ui/page";
import { Skeleton } from "@commerce/ui/skeleton";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { productsByIds } from "@/api/products";
import { ProductImage } from "@/components/product-image";
import { useListOrigin } from "@/hooks/use-list-origin";
import { useMediaQuery } from "@/hooks/use-media-query";
import { useRecentProducts } from "@/hooks/use-recent-products";
import { type ProductId, won } from "@/lib/products";
import { clearRecent } from "@/lib/recent-products";

/** 본문(72rem) 오른쪽에 막대를 놓을 자리가 있는 폭 */
const SIDE = "(min-width: 90rem)";

/**
 * 최근 본 상품 (ADR 0055). 넓은 화면은 본문 오른쪽에 따라다니는 막대, 좁으면 놓인 자리에 한 줄.
 * 본 적이 없거나 상품을 못 읽으면 자리도 없다. exclude 는 지금 보고 있는 상품. 넓은 본문(Page wide)에서만 쓴다
 */
export function RecentProducts({ exclude }: { exclude?: ProductId }) {
  const side = useMediaQuery(SIDE);
  const origin = useListOrigin();
  const ids = useRecentProducts().filter((id) => id !== exclude);
  const products = useQuery({
    queryKey: ["recent-products", ids],
    queryFn: async () => {
      const found = await productsByIds(ids);
      return ids.flatMap((id) => found[id] ?? []);
    },
    enabled: ids.length > 0,
  });
  if (ids.length === 0 || products.data?.length === 0) {
    return null;
  }
  const clear = (
    <Button type="button" variant="ghost" size="sm" onClick={clearRecent}>
      모두 지우기
    </Button>
  );
  const itemClass = side ? "w-full" : "w-28 shrink-0";
  const list = (
    <ul
      aria-label="최근 본 상품"
      className={side ? "flex flex-col gap-4 overflow-y-auto" : "flex gap-3 overflow-x-auto pb-2"}
    >
      {products.data
        ? products.data.map((p) => (
            <li key={p.id} className={itemClass}>
              <Link
                to={`/products/${encodeURIComponent(p.id)}`}
                state={origin}
                className="flex flex-col gap-1 text-sm hover:underline"
              >
                <ProductImage product={p} decorative className="w-full" />
                <span className="truncate">{p.name}</span>
                <span className={p.onSale ? "font-semibold" : "text-destructive"}>
                  {p.onSale ? won(p.price) : "판매 중지"}
                </span>
              </Link>
            </li>
          ))
        : // 읽는 동안 같은 크기로 자리를 잡아 아래 상품 목록이 밀리지 않게 한다
          ids.map((id) => (
            <li key={id} aria-hidden className={`flex flex-col gap-1 ${itemClass}`}>
              <Skeleton className="aspect-square w-full" />
              <Skeleton className="h-5 w-full" />
              <Skeleton className="h-5 w-16" />
            </li>
          ))}
    </ul>
  );
  return side ? (
    <aside
      aria-label="최근 본 상품"
      className="fixed top-32 left-[calc(50%+37rem)] flex max-h-[calc(100svh-10rem)] w-24 flex-col gap-3 text-xs"
    >
      <p className="font-semibold">최근 본 상품</p>
      {list}
      {clear}
    </aside>
  ) : (
    <Section title="최근 본 상품" action={clear}>
      {list}
    </Section>
  );
}
