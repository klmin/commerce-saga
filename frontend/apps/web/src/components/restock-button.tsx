import { ApiError, startLogin } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { cancelRestock, myRestockSubscriptions, subscribeRestock } from "@/api/restock";
import type { ProductId } from "@/lib/products";

/**
 * 품절 상품의 재입고 알림 신청·취소 (ADR 0026). 입고되면 알림 화면에 한 번 알림이 오고 신청은 끝난다.
 * 로그인하지 않았으면 신청 버튼이 로그인을 시작한다.
 * 이미 살 수 있게 됐으면(409 ALREADY_IN_STOCK) 재고를 다시 읽어 주문할 수 있게 한다
 */
export function RestockButton({ productId }: { productId: ProductId }) {
  const queryClient = useQueryClient();
  const signedIn = useSignedIn();
  const subscriptions = useQuery({
    queryKey: ["restock-subscriptions"],
    queryFn: myRestockSubscriptions,
    enabled: signedIn,
  });
  const [pending, setPending] = useState(false);
  const [message, setMessage] = useState<string>();
  const subscribed =
    signedIn && (subscriptions.data?.some((s) => s.productId === productId) ?? false);

  async function run(action: () => Promise<unknown>) {
    setPending(true);
    setMessage(undefined);
    try {
      await action();
    } catch (e) {
      if (e instanceof ApiError && e.status === 409 && e.problem?.reason === "ALREADY_IN_STOCK") {
        setMessage("그사이 입고되었습니다. 지금 주문할 수 있습니다.");
        await queryClient.invalidateQueries({ queryKey: ["stocks"] });
      } else {
        showError(e instanceof ApiError ? e.message : "잠시 뒤 다시 시도해 주세요.");
      }
    } finally {
      await queryClient.invalidateQueries({ queryKey: ["restock-subscriptions"] });
      setPending(false);
    }
  }

  if (signedIn && subscriptions.isPending) {
    return null;
  }
  return (
    <div className="flex flex-col gap-2" data-testid="restock">
      {subscribed ? (
        <div className="flex flex-wrap items-center gap-2">
          <span className="text-sm font-medium">재입고 알림 신청됨</span>
          <Button
            type="button"
            size="sm"
            variant="ghost"
            disabled={pending}
            onClick={() => void run(() => cancelRestock(productId))}
          >
            신청 취소
          </Button>
        </div>
      ) : (
        <Button
          type="button"
          variant="outline"
          className="self-start"
          disabled={pending}
          onClick={() =>
            void (signedIn ? run(() => subscribeRestock(productId)) : startLogin(true))
          }
        >
          재입고 알림 신청
        </Button>
      )}
      <p className="text-xs text-muted-foreground">
        입고되면 알림 화면으로 한 번 알려 드립니다. 수량이 적으면 금방 품절될 수 있습니다.
      </p>
      {message && (
        <p role="status" className="text-sm">
          {message}
        </p>
      )}
    </div>
  );
}
