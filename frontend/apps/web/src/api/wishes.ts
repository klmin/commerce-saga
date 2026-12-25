import { z } from "zod";

import { api } from "@commerce/bff/api";
import { isProductId, type ProductId } from "@/lib/products";

// 찜 (product-service, ADR 0050). 사용자는 로그인 세션(토큰의 sub)이고 내 찜만 다룬다

const wishes = z.object({ productIds: z.array(z.uuid()) });

/** 찜한 상품 id, 최근 것부터 (최대 200개) */
export async function myWishes(): Promise<ProductId[]> {
  return wishes.parse(await api<unknown>("/api/wishes")).productIds;
}

/** 찜하기·지우기. 여러 번 보내도 결과가 같다. 200개를 넘기면 ApiError(409) */
export async function setWish(productId: ProductId, wished: boolean): Promise<void> {
  if (!isProductId(productId)) {
    throw new Error(`invalid product id: ${String(productId)}`);
  }
  await api<unknown>(`/api/wishes/${encodeURIComponent(productId)}`, {
    method: wished ? "PUT" : "DELETE",
  });
}
