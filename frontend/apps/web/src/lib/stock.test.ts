import { describe, expect, it } from "vitest";

import { stockLabel, stockShortageMessage, stockState, stockStateOf } from "./stock";

describe("stockState", () => {
  it("확인 중·확인 불가·품절·적음·충분", () => {
    expect(stockLabel(stockState(3, true))).toBe("재고 확인 중");
    expect(stockLabel(stockState(undefined))).toBe("재고 확인 불가");
    expect(stockLabel(stockState(0))).toBe("품절");
    expect(stockLabel(stockState(-1))).toBe("품절");
    expect(stockLabel(stockState(5))).toBe("5개 남음");
    expect(stockLabel(stockState(6))).toBe("재고 6개");
  });

  it("검색 결과의 inStock 은 수량 없이 구매 가능·품절 (ADR 0025)", () => {
    expect(stockLabel(stockStateOf(true))).toBe("구매 가능");
    expect(stockLabel(stockStateOf(false))).toBe("품절");
  });
});

describe("stockShortageMessage", () => {
  it("모자란 상품을 품절·남은 수량으로 알린다 (409, ADR 0025)", () => {
    const products = [
      { id: "p1", name: "키보드" },
      { id: "p2", name: "마우스" },
    ];
    expect(
      stockShortageMessage(
        [
          { productId: "p1", available: 0 },
          { productId: "p2", available: 2 },
          { productId: "p9", available: 0 },
        ],
        products,
      ),
    ).toBe(
      "재고가 모자라 주문하지 않았습니다: 키보드(품절), 마우스(남은 수량 2개), 상품(품절). 수량을 줄이거나 그 상품을 빼고 다시 주문해 주세요.",
    );
  });
});
