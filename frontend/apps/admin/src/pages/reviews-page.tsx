import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { Stars } from "@commerce/ui/stars";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";

import { type AdminReview, reviewsPage, setReviewHidden } from "@/api/reviews";
import { ReviewReplyEditor } from "@/components/review-reply";
import { failureMessage, formatTime, pageNumber } from "@/lib/format";
import { useCustomerNames, useProductNames } from "@/lib/names";

/** 모든 평가와 리뷰. 문제가 있는 리뷰를 숨기거나 다시 보인다 */
export function ReviewsPage() {
  const [params] = useSearchParams();
  const page = pageNumber(params.get("page"));
  const reviews = useQuery({ queryKey: ["reviews", page], queryFn: () => reviewsPage(page) });
  const items = reviews.data?.items ?? [];
  const productName = useProductNames(items.map((r) => r.productId));
  const customerName = useCustomerNames(items.map((r) => r.userId));
  return (
    <Page title="리뷰 관리">
      <Section title="리뷰 관리">
        <p className="text-sm text-muted-foreground">
          숨긴 리뷰는 상품 화면과 평점에서 빠지고, 쓴 회원이 고치거나 지울 수 없습니다. 답글은 상품
          화면의 리뷰 아래에 &quot;판매자 답글&quot;로 보입니다.
        </p>
        {reviews.isError ? (
          <LoadError error={reviews.error} retry={() => void reviews.refetch()} />
        ) : !reviews.data ? (
          <ListSkeleton rows={5} />
        ) : items.length === 0 ? (
          <p className="text-sm text-muted-foreground">리뷰가 없습니다.</p>
        ) : (
          <ul aria-label="리뷰" className="flex flex-col divide-y text-sm">
            {items.map((review) => (
              <ReviewRow
                key={review.id}
                review={review}
                product={productName(review.productId)}
                customer={customerName(review.userId)}
              />
            ))}
          </ul>
        )}
        <nav aria-label="쪽" className="flex gap-2">
          {page > 0 && (
            <Button variant="outline" size="sm" asChild>
              <Link to={page > 1 ? `?page=${page - 1}` : "/reviews"}>이전</Link>
            </Button>
          )}
          {reviews.data?.hasNext && (
            <Button variant="outline" size="sm" asChild>
              <Link to={`?page=${page + 1}`}>다음</Link>
            </Button>
          )}
        </nav>
      </Section>
    </Page>
  );
}

function ReviewRow({
  review,
  product,
  customer,
}: {
  review: AdminReview;
  product: string;
  customer: string;
}) {
  const queryClient = useQueryClient();
  const toggle = useMutation({
    mutationFn: () => setReviewHidden(review.id, !review.hidden),
    onError: (e) => showError(failureMessage(e)),
    onSettled: () => queryClient.invalidateQueries({ queryKey: ["reviews"] }),
  });
  return (
    <li className="flex items-start justify-between gap-4 py-3">
      <div className={`flex min-w-0 flex-1 flex-col gap-1 ${review.hidden ? "opacity-60" : ""}`}>
        <div className="flex flex-wrap items-center gap-x-3">
          <Stars value={review.rating} />
          <Link to={`/products/${review.productId}`} className="font-medium hover:underline">
            {product}
          </Link>
          {review.hidden && <span className="text-xs font-medium text-destructive">숨김</span>}
        </div>
        <p className="break-words whitespace-pre-line">
          {review.body || <span className="text-muted-foreground">별점만 남긴 평가</span>}
        </p>
        <p className="text-xs text-muted-foreground">
          {customer} · {formatTime(review.updatedAt)}
        </p>
        <ReviewReplyEditor review={review} />
      </div>
      <Button
        type="button"
        size="sm"
        variant="outline"
        className="shrink-0"
        disabled={toggle.isPending}
        onClick={() => toggle.mutate()}
      >
        {review.hidden ? "다시 보이기" : "숨기기"}
      </Button>
    </li>
  );
}
