import { Button } from "@commerce/ui/button";
import { Input } from "@commerce/ui/input";
import { useState } from "react";

import { MAX_QUANTITY, parseQuantity } from "@/lib/orders/order-input";

/**
 * 수량 칸: −·+ 는 바로, 직접 쓴 값은 칸을 벗어나거나 Enter 를 누르면 반영한다. 1 ~ max 를 벗어나지 않고,
 * 숫자가 아니면 원래 값으로 돌아간다. 빼는 것은 수량 0 이 아니라 따로 둔 삭제로 한다
 */
export function QuantityStepper({
  name,
  value,
  max = MAX_QUANTITY,
  disabled = false,
  onChange,
}: {
  /** 화면 읽기 프로그램에 읽어 줄 상품 이름 */
  name: string;
  value: number;
  max?: number;
  disabled?: boolean;
  onChange: (quantity: number) => void;
}) {
  // 쓰는 중인 글자만 따로 든다. 반영한 뒤에는 늘 value 를 보여 저장에 실패해 되돌린 값도 그대로 따라간다
  const [draft, setDraft] = useState<string>();
  const typed = parseQuantity(draft ?? "") ?? value;

  function commit(next: number) {
    const quantity = Math.min(Math.max(next, 1), max);
    setDraft(undefined);
    if (quantity !== value) {
      onChange(quantity);
    }
  }

  return (
    <div className="flex items-center">
      <Button
        type="button"
        variant="outline"
        size="icon"
        className="rounded-r-none"
        aria-label={`${name} 하나 줄이기`}
        disabled={disabled || typed <= 1}
        onClick={() => commit(typed - 1)}
      >
        −
      </Button>
      <Input
        aria-label={`${name} 수량`}
        inputMode="numeric"
        className="w-14 rounded-none border-x-0 px-1 text-center tabular-nums"
        maxLength={String(MAX_QUANTITY).length}
        value={draft ?? value}
        disabled={disabled}
        onChange={(e) => setDraft(e.target.value)}
        onBlur={() => commit(typed)}
        onKeyDown={(e) => {
          if (e.key === "Enter") {
            // 주문 폼 안에서 Enter 가 주문을 보내지 않게
            e.preventDefault();
            commit(typed);
          }
        }}
      />
      <Button
        type="button"
        variant="outline"
        size="icon"
        className="rounded-l-none"
        aria-label={`${name} 하나 늘리기`}
        disabled={disabled || typed >= max}
        onClick={() => commit(typed + 1)}
      >
        +
      </Button>
    </div>
  );
}
