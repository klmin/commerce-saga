import { Button } from "@commerce/ui/button";
import { Section } from "@commerce/ui/page";
import { Skeleton } from "@commerce/ui/skeleton";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { productsByIds } from "@/api/products";
import { ProductImage } from "@/components/product-image";
import { useRecentProducts } from "@/hooks/use-recent-products";
import { type ProductId, won } from "@/lib/products";
import { clearRecent } from "@/lib/recent-products";

/** 최근 본 상품 한 줄 (ADR 0055). 보인 적이 없거나 상품을 못 읽으면 자리도 없다. exclude 는 지금 보고 있는 상품 */
export function RecentProducts({ exclude }: { exclude?: ProductId }) {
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
  return (
    <Section
      title="최근 본 상품"
      action={
        <Button type="button" variant="ghost" size="sm" onClick={clearRecent}>
          모두 지우기
        </Button>
      }
    >
      <ul aria-label="최근 본 상품" className="flex gap-3 overflow-x-auto pb-2">
        {products.data
          ? products.data.map((p) => (
              <li key={p.id} className="w-28 shrink-0">
                <Link
                  to={`/products/${encodeURIComponent(p.id)}`}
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
              <li key={id} aria-hidden className="flex w-28 shrink-0 flex-col gap-1">
                <Skeleton className="aspect-square w-full" />
                <Skeleton className="h-5 w-full" />
                <Skeleton className="h-5 w-16" />
              </li>
            ))}
      </ul>
    </Section>
  );
}
