import { Button } from "@commerce/ui/button";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useNavigate } from "react-router";

import { type Cart, type CartItem, getCart } from "@/api/cart";
import { productsByIds, stocksByProduct } from "@/api/products";
import { ProductImage } from "@/components/product-image";
import { QuantityStepper } from "@/components/quantity-stepper";
import { useChangeCart } from "@/hooks/use-change-cart";
import { cartItemName, cartOrderUrl, cartPrice } from "@/lib/cart";
import { MAX_QUANTITY } from "@/lib/orders/order-input";
import { type ProductId, won } from "@/lib/products";

function CartRow({
  item,
  imagePath,
  stock,
  orderable,
  selected,
  onSelect,
  onQuantity,
  onRemove,
}: {
  item: CartItem;
  imagePath?: string;
  stock?: number;
  orderable: boolean;
  selected: boolean;
  onSelect: (selected: boolean) => void;
  onQuantity: (quantity: number) => void;
  onRemove: () => void;
}) {
  const name = cartItemName(item);
  return (
    <li className="flex flex-wrap items-center gap-4 p-3">
      <input
        type="checkbox"
        aria-label={`${name} 선택`}
        className="size-4"
        checked={selected}
        disabled={!orderable}
        onChange={(e) => onSelect(e.target.checked)}
      />
      <ProductImage product={{ name, imagePath }} decorative className="w-16 shrink-0" />
      <div className="flex min-w-32 flex-1 flex-col">
        <Link
          to={`/products/${encodeURIComponent(item.productId)}`}
          className="font-medium hover:underline"
        >
          {name}
        </Link>
        <span className="text-sm text-muted-foreground">
          {item.onSale === false ? (
            <span className="text-destructive">판매 중지 (주문할 수 없음)</span>
          ) : item.priceChanged && item.currentPrice !== null ? (
            <span data-testid={`cart-price-changed-${item.productId}`}>
              담을 때 <s>{won(item.addedPrice)}</s> → 지금{" "}
              <span className="font-medium text-destructive">{won(item.currentPrice)}</span>
            </span>
          ) : (
            won(cartPrice(item))
          )}
        </span>
        {stock === 0 && <span className="text-sm text-destructive">품절 (주문할 수 없음)</span>}
        {stock !== undefined && stock > 0 && stock < item.quantity && (
          <span className="text-sm text-destructive">재고가 {stock}개 남았습니다</span>
        )}
      </div>
      <div className="flex w-full items-center justify-between gap-2 sm:w-auto sm:gap-4">
        <QuantityStepper
          name={name}
          value={item.quantity}
          max={Math.min(stock || MAX_QUANTITY, MAX_QUANTITY)}
          disabled={!orderable}
          onChange={onQuantity}
        />
        <span className="w-24 text-right text-sm font-medium tabular-nums">
          {won(cartPrice(item) * item.quantity)}
        </span>
        <Button
          type="button"
          variant="ghost"
          size="sm"
          aria-label={`${name} 삭제`}
          onClick={onRemove}
        >
          삭제
        </Button>
      </div>
    </li>
  );
}

/** 주문할 상품을 고르고 수량을 바꾼다. 쿠폰·포인트는 고른 상품만 담은 주문서에서 정한다 */
function CartContent({ cart }: { cart: Cart }) {
  const navigate = useNavigate();
  const { setQuantity, remove, saved } = useChangeCart();
  const [opening, setOpening] = useState(false);
  // 처음에는 모두 고른 상태라 뺀 것만 기억한다
  const [unselected, setUnselected] = useState<ProductId[]>([]);

  const ids = cart.items.map((i) => i.productId);
  const stocks = useQuery({
    queryKey: ["stocks", ids],
    queryFn: () => stocksByProduct(ids.map((id) => ({ id }))),
    enabled: ids.length > 0,
    placeholderData: (previous) => previous,
  });
  // 이미지는 상품에서 읽는다 (장바구니 응답에는 없다). 못 읽으면 자리 표시
  const details = useQuery({
    queryKey: ["products-by-ids", ids],
    queryFn: () => productsByIds(ids),
    enabled: ids.length > 0,
    placeholderData: (previous) => previous,
  });

  if (cart.items.length === 0) {
    return (
      <div className="flex flex-col items-start gap-3">
        <p className="text-sm text-muted-foreground">장바구니가 비어 있습니다.</p>
        <Button size="sm" asChild>
          <Link to="/">상품 보러 가기</Link>
        </Button>
      </div>
    );
  }

  // 재고를 모르면(확인 불가) 막지 않는다: 주문할 때 서버가 다시 확인한다
  const isOrderable = (i: CartItem) => i.onSale !== false && stocks.data?.[i.productId] !== 0;
  const orderable = cart.items.filter(isOrderable);
  const selected = orderable.filter((i) => !unselected.includes(i.productId));
  const selectedIds = selected.map((i) => i.productId);
  const allSelected = orderable.length > 0 && selected.length === orderable.length;
  const total = selected.reduce((sum, i) => sum + cartPrice(i) * i.quantity, 0);

  /** 바꾼 수량이 저장된 뒤에 연다. 먼저 열면 주문서가 예전 수량을 읽는다 */
  async function openOrderSheet() {
    setOpening(true);
    if (await saved()) {
      void navigate(cartOrderUrl(selectedIds));
    } else {
      setOpening(false);
    }
  }

  return (
    // 저장을 기다리는 동안 선택·수량이 바뀌면 화면과 주문서가 달라지므로 모두 잠근다
    <fieldset disabled={opening} className="flex min-w-0 flex-col gap-4">
      {!cart.pricesAvailable && (
        <p role="status" className="text-sm text-muted-foreground">
          지금 가격을 확인할 수 없어 담을 때 가격으로 보여 드립니다. 주문할 때 다시 확인합니다.
        </p>
      )}
      <div className="flex items-center justify-between">
        <label className="flex items-center gap-2 text-sm">
          <input
            type="checkbox"
            className="size-4"
            checked={allSelected}
            disabled={orderable.length === 0}
            onChange={(e) => setUnselected(e.target.checked ? [] : ids)}
          />
          전체 선택 ({selected.length}/{orderable.length})
        </label>
        <Button
          type="button"
          variant="outline"
          size="sm"
          disabled={selected.length === 0}
          onClick={() => remove(selectedIds)}
        >
          선택 삭제
        </Button>
      </div>
      <ul className="flex flex-col divide-y rounded-md border" aria-label="장바구니 상품">
        {cart.items.map((i) => (
          <CartRow
            key={i.productId}
            item={i}
            imagePath={details.data?.[i.productId]?.imagePath}
            stock={stocks.data?.[i.productId]}
            orderable={isOrderable(i)}
            selected={selectedIds.includes(i.productId)}
            onSelect={(checked) =>
              setUnselected((now) =>
                checked ? now.filter((id) => id !== i.productId) : [...now, i.productId],
              )
            }
            onQuantity={(quantity) => setQuantity(i.productId, quantity)}
            onRemove={() => remove([i.productId])}
          />
        ))}
      </ul>
      <div className="flex items-center justify-between border-t pt-4">
        <span className="text-sm text-muted-foreground">선택한 상품 금액</span>
        <span className="text-lg font-semibold" data-testid="cart-total">
          {won(total)}
        </span>
      </div>
      <Button type="button" disabled={selected.length === 0} onClick={() => void openOrderSheet()}>
        {selected.length === 0
          ? "주문할 상품을 선택해 주세요"
          : `선택한 상품 ${selected.length}개 주문하기`}
      </Button>
    </fieldset>
  );
}

export function CartPage() {
  const cart = useQuery({ queryKey: ["cart"], queryFn: getCart });
  return (
    <Page title="장바구니">
      <Section title="장바구니">
        {cart.isPending ? (
          <ListSkeleton />
        ) : cart.isError ? (
          <LoadError error={cart.error} retry={() => cart.refetch()} />
        ) : (
          <CartContent cart={cart.data} />
        )}
      </Section>
    </Page>
  );
}
