import { startLogin } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";

import { getCart, putCartItem } from "@/api/cart";
import { showCartError } from "@/lib/cart-errors";
import { MAX_QUANTITY } from "@/lib/orders/order-input";
import type { ProductId } from "@/lib/products";

/**
 * 장바구니 담기 (목록 카드·상세). 이미 있으면 그만큼 더한다(최대 MAX_QUANTITY). 결과는 장바구니 화면에서 본다.
 * 실패하면 그 화면에 그대로 두고 알림 창으로 이유를 알린다.
 * 로그인하지 않았으면 로그인하고 보던 화면으로 돌아온다
 */
export function useAddToCart() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const signedIn = useSignedIn();
  const [adding, setAdding] = useState<ProductId>();

  async function add(productId: ProductId, quantity = 1) {
    if (!signedIn) {
      return startLogin(true);
    }
    setAdding(productId);
    try {
      const current = (await getCart()).items.find((i) => i.productId === productId)?.quantity ?? 0;
      // 받은 장바구니로 캐시를 바꾼 뒤 옮긴다. 옛 캐시로 장바구니 주문 폼이 먼저 그려지면 방금 담은 상품이 빠진 채 주문될 수 있다
      queryClient.setQueryData(
        ["cart"],
        await putCartItem(productId, Math.min(current + quantity, MAX_QUANTITY)),
      );
      void navigate("/cart");
    } catch (e) {
      showCartError(e);
    } finally {
      setAdding(undefined);
    }
  }

  return { add, adding };
}
