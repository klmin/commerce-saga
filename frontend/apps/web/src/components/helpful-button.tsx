import { ApiError, startLogin } from "@commerce/bff/api";
import { useMe } from "@commerce/bff/session";
import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { myHelpfuls, type ProductReview, type ReviewsPage, setHelpful } from "@/api/reviews";
import type { ProductId } from "@/lib/products";

/**
 * 리뷰의 "도움돼요"와 누른 회원 수 (ADR 0052). 다시 누르면 취소한다.
 * 내가 쓴 리뷰에는 수만 보이고, 로그인하지 않았으면 로그인하고 보던 상품으로 돌아온다
 */
export function HelpfulButton({
  productId,
  review,
}: {
  productId: ProductId;
  review: ProductReview;
}) {
  const queryClient = useQueryClient();
  const me = useMe().data;
  const key = ["my-helpfuls", productId];
  const mine = useQuery({
    queryKey: key,
    queryFn: () => myHelpfuls(productId),
    enabled: Boolean(me),
  });
  const marked = Boolean(me && mine.data?.includes(review.id));
  const toggle = useMutation({
    mutationFn: (next: boolean) => setHelpful(review.id, next),
    // 다시 읽으면 도움순에서 누른 리뷰가 자리를 옮긴다. 보이는 값만 바꾸고, 순서는 더 볼 때 맞춘다
    onSuccess: (_, next) => {
      queryClient.setQueryData<string[]>(key, (ids = []) =>
        next ? [...ids, review.id] : ids.filter((id) => id !== review.id),
      );
      queryClient.setQueriesData<{ pages: ReviewsPage[]; pageParams: unknown[] }>(
        { queryKey: ["reviews", productId] },
        (data) =>
          data && {
            ...data,
            pages: data.pages.map((page) => ({
              ...page,
              items: page.items.map((r) =>
                r.id === review.id ? { ...r, helpful: r.helpful + (next ? 1 : -1) } : r,
              ),
            })),
          },
      );
    },
    onError: (e) => showError(e instanceof ApiError ? e.message : "잠시 뒤 다시 시도해 주세요."),
  });
  const count = review.helpful > 0 ? ` ${review.helpful.toLocaleString("ko-KR")}` : "";

  if (me?.userId === review.userId) {
    return count && <p className="text-sm text-muted-foreground">도움돼요{count}</p>;
  }
  return (
    <Button
      type="button"
      variant="outline"
      size="sm"
      aria-pressed={marked}
      className={`mt-1 self-start ${marked ? "border-primary font-semibold" : "text-muted-foreground"}`}
      // 내가 눌렀는지 읽기 전에는 무엇으로 바꿀지 모른다
      disabled={toggle.isPending || Boolean(me && !mine.data)}
      onClick={() => (me ? toggle.mutate(!marked) : void startLogin(true))}
    >
      도움돼요{count}
    </Button>
  );
}
