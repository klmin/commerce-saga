import type { CartItem } from "@/api/cart";
import { type Product, type ProductId, productName } from "@/lib/products";

/** 지금 가격. 못 읽었으면 담을 때 가격 (주문할 때 서버가 다시 확인한다) */
export function cartPrice(item: CartItem): number {
  return item.currentPrice ?? item.addedPrice;
}

export function cartItemName(item: CartItem): string {
  return item.name ?? productName(item.productId);
}

/** 주문서에 넣을 상품: 고른 것 중 판매 중인 것만 */
export function cartProducts(
  items: readonly CartItem[],
  selected: readonly ProductId[],
): Product[] {
  return items
    .filter((i) => selected.includes(i.productId) && i.onSale !== false)
    .map((i) => ({
      id: i.productId,
      name: cartItemName(i),
      price: cartPrice(i),
      description: "",
      onSale: true,
    }));
}

/** 장바구니에서 고른 상품만 담은 주문서 주소 */
export function cartOrderUrl(selected: readonly ProductId[]): string {
  return `/orders/new?cart=${selected.join(",")}`;
}
