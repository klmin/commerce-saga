import { Button } from "@commerce/ui/button";
import { Card, CardContent } from "@commerce/ui/card";
import { useEffect } from "react";

export type Processing = "payment" | "cancel";

const TEXT: Record<Processing, { title: string; note: string }> = {
  payment: {
    title: "결제를 확인하고 있습니다",
    note: "결제가 끝나면 주문 결과를 보여 드립니다. 잠시만 기다려 주세요.",
  },
  cancel: {
    title: "취소를 처리하고 있습니다",
    note: "취소가 끝나면 결과를 보여 드립니다. 잠시만 기다려 주세요.",
  },
};

// 보통 몇 초면 끝난다. 결제 결과를 몰라 PG 조회를 기다리는 등 길어지면 진행 상황 화면을 보여 준다
const GIVE_UP_MS = 30_000;

/** 결제·취소를 낸 뒤 결과가 날 때까지 주문 화면 대신 보인다. 처리는 서버가 하므로 화면을 떠나도 계속된다 */
export function ProcessingNotice({ kind, onSkip }: { kind: Processing; onSkip: () => void }) {
  useEffect(() => {
    const timer = setTimeout(onSkip, GIVE_UP_MS);
    return () => clearTimeout(timer);
  }, [onSkip]);

  return (
    <Card>
      <CardContent className="flex flex-col items-center gap-4 py-16 text-center">
        <span
          aria-hidden="true"
          className="size-10 animate-spin rounded-full border-4 border-muted border-t-primary"
        />
        <div role="status" className="flex flex-col gap-1">
          <p className="text-lg font-semibold">{TEXT[kind].title}</p>
          <p className="text-sm text-muted-foreground">{TEXT[kind].note}</p>
        </div>
        <Button variant="ghost" size="sm" onClick={onSkip}>
          진행 상황 보기
        </Button>
      </CardContent>
    </Card>
  );
}
