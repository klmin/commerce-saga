import { ApiError } from "@commerce/bff/api";
import { showError } from "@commerce/ui/error-alert";

/** 장바구니 변경 실패를 알린다 (판매 중지·없는 상품 422, product-service 장애 503) */
export function showCartError(error: unknown) {
  showError(cartErrorMessage(error), "장바구니를 바꾸지 못했습니다");
}

function cartErrorMessage(error: unknown): string {
  if (error instanceof ApiError && error.status === 422) {
    return "판매 중지됐거나 없는 상품이라 담을 수 없습니다.";
  }
  if (error instanceof ApiError && error.status === 503) {
    return "상품 정보를 확인할 수 없어 지금은 담을 수 없습니다. 잠시 뒤 다시 시도해 주세요.";
  }
  console.error("cart change failed", error);
  return "잠시 뒤 다시 시도해 주세요.";
}
