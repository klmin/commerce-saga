/** 재고 상태 문구 (목록 카드·상세). 몇 개 안 남았으면 알려 준다 */
export const LOW_STOCK = 5;

export type StockState =
  | { kind: "checking" }
  | { kind: "unknown" }
  | { kind: "soldOut" }
  | { kind: "available" }
  | { kind: "low"; available: number }
  | { kind: "inStock"; available: number };

export function stockState(available: number | undefined, pending = false): StockState {
  if (pending) return { kind: "checking" };
  if (available === undefined) return { kind: "unknown" };
  if (available <= 0) return { kind: "soldOut" };
  if (available <= LOW_STOCK) return { kind: "low", available };
  return { kind: "inStock", available };
}

/** 검색 결과의 inStock 으로 (목록 카드, ADR 0025). 수량은 모른다: 살 수 있음·품절만 */
export function stockStateOf(inStock: boolean): StockState {
  return inStock ? { kind: "available" } : { kind: "soldOut" };
}

export function stockLabel(state: StockState): string {
  switch (state.kind) {
    case "checking":
      return "재고 확인 중";
    case "unknown":
      return "재고 확인 불가";
    case "soldOut":
      return "품절";
    case "available":
      return "구매 가능";
    case "low":
      return `${state.available}개 남음`;
    case "inStock":
      return `재고 ${state.available.toLocaleString("ko-KR")}개`;
  }
}

/**
 * 주문 전 재고 확인에서 모자랄 때(409) 안내 (ADR 0025). 확인한 순간의 가용 수량을 함께 보인다.
 * 이름을 모르는 상품은 "상품"으로 쓴다
 */
export function stockShortageMessage(
  shortages: { productId: string; available: number }[],
  products: { id: string; name: string }[],
): string {
  const names = shortages.map((s) => {
    const name = products.find((p) => p.id === s.productId)?.name ?? "상품";
    return s.available > 0 ? `${name}(남은 수량 ${s.available}개)` : `${name}(품절)`;
  });
  return `재고가 모자라 주문하지 않았습니다: ${names.join(", ")}. 수량을 줄이거나 그 상품을 빼고 다시 주문해 주세요.`;
}
