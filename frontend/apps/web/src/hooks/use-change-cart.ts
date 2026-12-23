import { useMutation, useQueryClient } from "@tanstack/react-query";

import { type Cart, putCartItem, removeCartItem } from "@/api/cart";
import { showCartError } from "@/lib/cart-errors";
import type { ProductId } from "@/lib/products";

const CART = ["cart"];

type Change = { productId: ProductId; quantity: number };

function applied(cart: Cart, { productId, quantity }: Change): Cart {
  return {
    ...cart,
    items:
      quantity === 0
        ? cart.items.filter((i) => i.productId !== productId)
        : cart.items.map((i) => (i.productId === productId ? { ...i, quantity } : i)),
  };
}

/**
 * 장바구니 수량 변경·삭제. 화면은 바로 바꾸고 요청은 누른 순서대로 하나씩 보낸다(scope).
 * 앞 요청의 응답이 뒤에 누른 값을 덮지 않게 마지막 응답만 화면에 반영하고, 실패하면 알린 뒤 서버 값으로 되돌린다
 */
export function useChangeCart() {
  const queryClient = useQueryClient();
  const isLast = () => queryClient.isMutating({ mutationKey: CART }) === 1;
  const { mutate } = useMutation({
    mutationKey: CART,
    scope: { id: "cart" },
    mutationFn: ({ productId, quantity }: Change) =>
      quantity === 0 ? removeCartItem(productId) : putCartItem(productId, quantity),
    onMutate: async (change) => {
      await queryClient.cancelQueries({ queryKey: CART });
      queryClient.setQueryData<Cart>(CART, (cart) => cart && applied(cart, change));
    },
    onSuccess: (cart) => {
      if (isLast()) {
        queryClient.setQueryData(CART, cart);
      }
    },
    onError: (e) => {
      showCartError(e);
      return queryClient.invalidateQueries({ queryKey: CART });
    },
  });

  return {
    setQuantity: (productId: ProductId, quantity: number) => mutate({ productId, quantity }),
    remove: (productIds: readonly ProductId[]) =>
      productIds.forEach((productId) => mutate({ productId, quantity: 0 })),
  };
}
