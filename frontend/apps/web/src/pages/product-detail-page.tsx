import { ApiError } from "@commerce/bff/api";
import { Button } from "@commerce/ui/button";
import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { LoadError, Page } from "@commerce/ui/page";
import { FormSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { useId, useState } from "react";
import { Link, useNavigate, useParams } from "react-router";

import { getProduct, stocksByProduct } from "@/api/products";
import { ProductCoupons } from "@/components/product-coupons";
import { ProductDetailInfo } from "@/components/product-detail-info";
import { ProductImage } from "@/components/product-image";
import { ProductReviews } from "@/components/product-reviews";
import { RecentProducts } from "@/components/recent-products";
import { RestockButton } from "@/components/restock-button";
import { WishButton } from "@/components/wish-button";
import { useAddToCart } from "@/hooks/use-add-to-cart";
import { useCategories } from "@/hooks/use-categories";
import { useListOrigin } from "@/hooks/use-list-origin";
import { useRecordRecent } from "@/hooks/use-recent-products";
import { categoryUrl } from "@/lib/search";
import { MAX_QUANTITY, parseQuantity } from "@/lib/orders/order-input";
import { isProductId, type Product, won } from "@/lib/products";
import { stockLabel, stockState } from "@/lib/stock";

import { NotFoundPage } from "./not-found-page";

function Detail({ product }: { product: Product }) {
  const id = useId();
  const navigate = useNavigate();
  const { add, adding } = useAddToCart();
  const categories = useCategories();
  const stock = useQuery({
    queryKey: ["stocks", [product.id]],
    queryFn: () => stocksByProduct([product]),
  });
  const [quantity, setQuantity] = useState("1");
  const [error, setError] = useState<string>();
  const state = stockState(stock.data?.[product.id], stock.isPending);
  const category = categories.data?.find((c) => c.code === product.categoryCode);

  function withQuantity(next: (n: number) => void) {
    const n = parseQuantity(quantity);
    if (n === undefined) {
      setError(`수량은 1 ~ ${MAX_QUANTITY.toLocaleString("ko-KR")} 사이로 입력하세요.`);
      return;
    }
    setError(undefined);
    next(n);
  }

  return (
    <article className="grid gap-8 md:grid-cols-2">
      <ProductImage product={product} className="w-full" />
      <div className="flex flex-col gap-4">
        {category && (
          <Link
            to={categoryUrl(category.code, new URLSearchParams())}
            className="self-start text-sm text-muted-foreground hover:underline"
          >
            {category.name}
          </Link>
        )}
        <div className="flex items-start justify-between gap-4">
          <h1 className="text-2xl font-bold">{product.name}</h1>
          <WishButton product={product} className="shrink-0" />
        </div>
        <p className="text-2xl font-semibold" data-testid="detail-price">
          {won(product.price)}
        </p>
        {product.onSale && <ProductCoupons />}
        <p
          className={`text-sm ${
            state.kind === "soldOut" || state.kind === "low"
              ? "text-destructive"
              : "text-muted-foreground"
          }`}
          data-testid="detail-stock"
        >
          {stockLabel(state)}
        </p>
        {product.description && (
          <p className="text-sm whitespace-pre-line text-muted-foreground">{product.description}</p>
        )}

        {product.onSale ? (
          <form
            className="flex flex-col gap-3 border-t pt-4"
            noValidate
            onSubmit={(e) => {
              e.preventDefault();
              withQuantity((n) => void add(product.id, n));
            }}
          >
            <div className="flex flex-col gap-1">
              <Label htmlFor={`${id}-quantity`}>수량</Label>
              <Input
                id={`${id}-quantity`}
                inputMode="numeric"
                pattern="\d*"
                maxLength={String(MAX_QUANTITY).length}
                className="w-24 text-right"
                value={quantity}
                onChange={(e) => setQuantity(e.target.value)}
              />
            </div>
            {state.kind === "soldOut" && (
              <p className="text-sm text-muted-foreground">
                품절된 상품은 주문할 수 없습니다. 입고되면 다시 주문할 수 있습니다.
              </p>
            )}
            {/* 품절이면 재입고 알림을 신청할 수 있다 (ADR 0026) */}
            {state.kind === "soldOut" && <RestockButton productId={product.id} />}
            <div className="flex flex-wrap gap-2">
              <Button type="submit" variant="outline" disabled={adding !== undefined}>
                장바구니 담기
              </Button>
              <Button
                type="button"
                // 품절이면 주문하지 않는다 (ADR 0025). 재고는 이 화면을 열 때 inventory 에서 바로 읽은 값
                disabled={state.kind === "soldOut"}
                onClick={() =>
                  withQuantity(
                    (n) =>
                      void navigate(
                        `/orders/new?productId=${encodeURIComponent(product.id)}&quantity=${n}`,
                      ),
                  )
                }
              >
                바로 주문
              </Button>
            </div>
            {error && (
              <p role="alert" className="text-sm text-destructive">
                {error}
              </p>
            )}
            <p className="text-xs text-muted-foreground">
              가격은 주문할 때 다시 확인합니다. 그사이 바뀌면 바뀐 가격을 보여 드리고 확인을
              받습니다.
            </p>
          </form>
        ) : (
          <p role="status" className="border-t pt-4 text-sm font-medium text-destructive">
            판매가 중지된 상품입니다. 주문할 수 없습니다.
          </p>
        )}
      </div>
    </article>
  );
}

export function ProductDetailPage() {
  const { productId: raw = "" } = useParams();
  const origin = useListOrigin();
  const valid = isProductId(raw);
  const productId = raw.toLowerCase();
  const product = useQuery({
    queryKey: ["product", productId],
    queryFn: () => getProduct(productId),
    enabled: valid,
  });
  useRecordRecent(product.data?.id);
  // UUID 가 아니거나 없는 상품이면 같은 화면
  if (!valid || (product.error instanceof ApiError && product.error.status === 404)) {
    return <NotFoundPage />;
  }
  return (
    <Page title={product.data?.name} wide>
      <Button variant="ghost" size="sm" asChild className="self-start">
        <Link to={{ pathname: "/", search: origin?.listSearch }}>← 상품 목록</Link>
      </Button>
      {product.isError ? (
        <LoadError error={product.error} retry={() => product.refetch()} />
      ) : product.isPending ? (
        <FormSkeleton fields={4} />
      ) : (
        <>
          {/* 다른 상품으로 넘어가면 앞 상품의 수량·오류를 남기지 않는다 */}
          <Detail key={`detail-${productId}`} product={product.data} />
          <ProductDetailInfo productId={productId} />
          <ProductReviews key={productId} productId={productId} />
          <RecentProducts exclude={productId} />
        </>
      )}
    </Page>
  );
}
