import { Button } from "@commerce/ui/button";
import { LoadError } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";

import { productNames } from "@/api/products";
import { cancelRestock, myRestockSubscriptions } from "@/api/restock";
import { formatTime } from "@/lib/orders/format";
import { productName, type ProductId } from "@/lib/products";

/** 내 재입고 알림 신청 목록과 취소 (ADR 0026). 알림을 받았거나 취소한 신청은 빠진다 */
export function RestockSubscriptions() {
  const queryClient = useQueryClient();
  const subscriptions = useQuery({
    queryKey: ["restock-subscriptions"],
    queryFn: myRestockSubscriptions,
  });
  const ids = subscriptions.data?.map((s) => s.productId) ?? [];
  const names = useQuery({
    queryKey: ["product-names", ids],
    queryFn: () => productNames(ids),
    enabled: ids.length > 0,
  });
  const [cancelling, setCancelling] = useState<ProductId>();

  async function cancel(productId: ProductId) {
    setCancelling(productId);
    try {
      await cancelRestock(productId);
    } finally {
      await queryClient.invalidateQueries({ queryKey: ["restock-subscriptions"] });
      setCancelling(undefined);
    }
  }

  if (subscriptions.isPending) {
    return <ListSkeleton rows={2} />;
  }
  if (subscriptions.isError) {
    return <LoadError error={subscriptions.error} retry={() => subscriptions.refetch()} />;
  }
  if (subscriptions.data.length === 0) {
    return (
      <p className="text-sm text-muted-foreground">
        신청한 재입고 알림이 없습니다. 품절 상품의 상세 화면에서 신청할 수 있습니다.
      </p>
    );
  }
  return (
    <ul aria-label="재입고 알림 신청" className="flex flex-col divide-y">
      {subscriptions.data.map((s) => (
        <li key={s.productId} className="flex items-center gap-4 py-3">
          <div className="flex flex-1 flex-col">
            <Link to={`/products/${encodeURIComponent(s.productId)}`} className="hover:underline">
              {productName(s.productId, names.data)}
            </Link>
            <span className="text-sm text-muted-foreground">{formatTime(s.createdAt)} 신청</span>
          </div>
          <Button
            type="button"
            size="sm"
            variant="ghost"
            disabled={cancelling !== undefined}
            onClick={() => void cancel(s.productId)}
          >
            신청 취소
          </Button>
        </li>
      ))}
    </ul>
  );
}
