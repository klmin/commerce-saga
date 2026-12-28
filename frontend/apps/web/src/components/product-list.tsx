import { Button } from "@commerce/ui/button";
import { formatRating } from "@commerce/ui/stars";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { stocksByProduct } from "@/api/products";
import { ProductImage } from "@/components/product-image";
import { WishButton } from "@/components/wish-button";
import { useAddToCart } from "@/hooks/use-add-to-cart";
import { useCategories } from "@/hooks/use-categories";
import { useListOrigin } from "@/hooks/use-list-origin";
import { useRatings } from "@/hooks/use-ratings";
import { type Product, won } from "@/lib/products";
import { stockLabel, stockState, stockStateOf } from "@/lib/stock";

/** 상품 카드 그리드 (홈 목록·찜한 상품) */
export function ProductList({ products }: { products: Product[] }) {
  const { add, adding } = useAddToCart();
  const origin = useListOrigin();
  const categories = useCategories();
  const ratings = useRatings(products.map((p) => p.id));
  // 검색 결과면 inStock 이 함께 온다. product 목록(검색 503 대체)일 때만 상품별 재고를 읽는다
  const fromSearch = products.every((p) => p.inStock !== undefined);
  const stocks = useQuery({
    queryKey: ["stocks", products.map((p) => p.id)],
    queryFn: () => stocksByProduct(products),
    enabled: !fromSearch,
  });

  return (
    <ul aria-label="상품 목록" className="grid grid-cols-2 gap-4 lg:grid-cols-3 xl:grid-cols-4">
      {products.map((p) => {
        const state =
          p.inStock !== undefined
            ? stockStateOf(p.inStock)
            : stockState(stocks.data?.[p.id], stocks.isPending);
        const rating = ratings.get(p.id);
        const detail = `/products/${encodeURIComponent(p.id)}`;
        const category = categories.data?.find((c) => c.code === p.categoryCode)?.name;
        return (
          <li
            key={p.id}
            className="relative flex flex-col overflow-hidden rounded-lg border bg-card text-card-foreground shadow-xs"
          >
            {/* 이미지도 상세로 가지만 이름 링크와 같은 곳이라 탭 순서·읽기에서는 뺀다 */}
            <Link
              to={detail}
              state={origin}
              tabIndex={-1}
              aria-hidden="true"
              className="relative block"
            >
              <ProductImage product={p} decorative className="w-full rounded-none" />
              {p.onSale && state.kind === "soldOut" && (
                <span className="absolute top-2 left-2 rounded bg-foreground/80 px-2 py-0.5 text-xs font-medium text-background">
                  품절
                </span>
              )}
            </Link>
            <WishButton product={p} className="absolute top-2 right-2" />
            <div className="flex flex-1 flex-col gap-1 p-3">
              {category && <span className="text-xs text-muted-foreground">{category}</span>}
              <h3 className="line-clamp-2 font-medium break-words">
                <Link to={detail} state={origin} className="hover:underline">
                  {p.name}
                </Link>
              </h3>
              <p className="font-semibold">{won(p.price)}</p>
              {rating && (
                <p className="text-xs text-muted-foreground">
                  <span aria-hidden className="text-amber-500">
                    ★
                  </span>{" "}
                  <span className="sr-only">평점 </span>
                  {formatRating(rating.average)}{" "}
                  <span>({rating.ratings.toLocaleString("ko-KR")})</span>
                </p>
              )}
              <p
                className={`text-xs ${
                  !p.onSale || state.kind === "soldOut" || state.kind === "low"
                    ? "text-destructive"
                    : "text-muted-foreground"
                }`}
              >
                {p.onSale ? stockLabel(state) : "판매 중지"}
              </p>
              <div className="mt-auto flex gap-2 pt-2">
                {/* 좁은 카드에 버튼 둘이 들어가지 않아 판매 중지면 하나만 */}
                {p.onSale && (
                  <Button
                    type="button"
                    size="sm"
                    variant="outline"
                    className="flex-1"
                    aria-label={`${p.name} 장바구니 담기`}
                    disabled={adding !== undefined}
                    onClick={() => add(p.id)}
                  >
                    담기
                  </Button>
                )}
                {!p.onSale || state.kind === "soldOut" ? (
                  // 품절이면 주문하지 않는다 (ADR 0025). 서버도 주문 전에 확인해 409
                  <Button size="sm" variant="outline" className="flex-1" disabled>
                    {p.onSale ? "품절" : "판매 중지"}
                  </Button>
                ) : (
                  <Button size="sm" className="flex-1" asChild>
                    <Link to={`/orders/new?productId=${encodeURIComponent(p.id)}`}>주문</Link>
                  </Button>
                )}
              </div>
            </div>
          </li>
        );
      })}
    </ul>
  );
}
