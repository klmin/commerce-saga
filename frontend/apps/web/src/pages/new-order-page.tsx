import { Button } from "@commerce/ui/button";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { FormSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";

import { getCart } from "@/api/cart";
import { myPointBalance } from "@/api/points";
import { getProduct, productsByIds, stocksByProduct } from "@/api/products";
import { OrderForm } from "@/components/order-form";
import { cartProducts } from "@/lib/cart";
import { parseQuantity } from "@/lib/orders/order-input";
import { isProductId, type Product, type ProductId } from "@/lib/products";

function OrderSheet({
  products,
  quantities,
  fromCart = false,
}: {
  products: Product[];
  quantities: Record<ProductId, number>;
  fromCart?: boolean;
}) {
  const ids = products.map((p) => p.id);
  const stocks = useQuery({
    queryKey: ["stocks", ids],
    queryFn: () => stocksByProduct(products),
    enabled: ids.length > 0,
  });
  const balance = useQuery({ queryKey: ["points", "balance"], queryFn: myPointBalance });

  if (products.length === 0) {
    return <NothingToOrder />;
  }
  if (stocks.isPending) {
    return <FormSkeleton fields={3} />;
  }
  return (
    <OrderForm
      // 고른 상품·수량이 바뀌면 새 폼(새 Idempotency-Key). 이 폼에서 다시 누르는 것은 같은 주문으로 처리된다
      key={ids.map((id) => `${id}:${quantities[id]}`).join(",")}
      products={products}
      stocks={stocks.data ?? {}}
      pointBalance={balance.data}
      initialQuantities={quantities}
      fromCart={fromCart}
    />
  );
}

function NothingToOrder() {
  return (
    <div className="flex flex-col items-start gap-3">
      <p className="text-sm text-muted-foreground">
        주문할 상품이 없습니다. 상품이나 장바구니에서 골라 주세요.
      </p>
      <div className="flex gap-2">
        <Button size="sm" asChild>
          <Link to="/">상품 보러 가기</Link>
        </Button>
        <Button size="sm" variant="outline" asChild>
          <Link to="/cart">장바구니</Link>
        </Button>
      </div>
    </div>
  );
}

/** 바로 주문: 상품 하나 */
function DirectOrder({ productId, quantity }: { productId: ProductId; quantity: number }) {
  const product = useQuery({
    queryKey: ["product", productId],
    queryFn: () => getProduct(productId),
  });
  if (product.isError) {
    return <LoadError error={product.error} retry={() => product.refetch()} />;
  }
  if (product.isPending) {
    return <FormSkeleton fields={3} />;
  }
  return (
    <OrderSheet
      products={product.data.onSale ? [product.data] : []}
      quantities={{ [productId]: quantity }}
    />
  );
}

/** 장바구니에서 고른 상품만 */
function CartOrder({ selected }: { selected: ProductId[] }) {
  const cart = useQuery({ queryKey: ["cart"], queryFn: getCart });
  // 이미지만 상품에서 읽는다. 못 읽으면 자리 표시
  const details = useQuery({
    queryKey: ["products-by-ids", selected],
    queryFn: () => productsByIds(selected),
  });
  if (cart.isError) {
    return <LoadError error={cart.error} retry={() => cart.refetch()} />;
  }
  if (cart.isPending) {
    return <FormSkeleton fields={3} />;
  }
  return (
    <OrderSheet
      products={cartProducts(cart.data.items, selected).map((p) => ({
        ...p,
        imagePath: details.data?.[p.id]?.imagePath,
      }))}
      quantities={Object.fromEntries(cart.data.items.map((i) => [i.productId, i.quantity]))}
      fromCart
    />
  );
}

/** 주문서: 고른 상품만 보인다. 바로 주문(?productId=&quantity=) 또는 장바구니에서 고른 상품(?cart=id,id) */
export function NewOrderPage() {
  const [params] = useSearchParams();
  const productId = params.get("productId")?.toLowerCase();
  const selected = (params.get("cart") ?? "").toLowerCase().split(",").filter(isProductId);

  return (
    <Page title="주문하기">
      <Section title="주문하기">
        {selected.length > 0 ? (
          <CartOrder selected={selected} />
        ) : isProductId(productId) ? (
          <DirectOrder
            productId={productId}
            quantity={parseQuantity(params.get("quantity") ?? "") ?? 1}
          />
        ) : (
          <NothingToOrder />
        )}
      </Section>
    </Page>
  );
}
