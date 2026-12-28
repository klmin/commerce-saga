import { startLogin } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { shortId } from "@commerce/bff/short-id";
import { Button } from "@commerce/ui/button";
import { LoadError } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { formatRating, Stars } from "@commerce/ui/stars";
import {
  keepPreviousData,
  useInfiniteQuery,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import { useLocation } from "react-router";

import {
  FIRST_REVIEWS,
  myReview,
  nicknames,
  type ProductReview,
  type Rating,
  type ReviewSort,
  reviewsOf,
} from "@/api/reviews";
import { HelpfulButton } from "@/components/helpful-button";
import { ReviewForm } from "@/components/review-form";
import { type ProductId, REVIEWS_HASH } from "@/lib/products";

const SORTS: readonly [ReviewSort, string][] = [
  ["latest", "최신순"],
  ["helpful", "도움순"],
];

const koreanDate = (at: string) =>
  new Date(at).toLocaleDateString("ko-KR", { timeZone: "Asia/Seoul" });

const count = (n: number) => n.toLocaleString("ko-KR");

/** 상품 상세의 리뷰 (ADR 0051). 별점은 필수, 글은 선택이라 별점만 남긴 것도 리뷰로 센다. 못 읽어도 위의 주문 버튼은 그대로 쓸 수 있다 */
export function ProductReviews({ productId }: { productId: ProductId }) {
  const queryClient = useQueryClient();
  const ref = useRef<HTMLElement>(null);
  const linked = useLocation().hash === REVIEWS_HASH;
  const [sort, setSort] = useState<ReviewSort>("latest");
  const reviews = useInfiniteQuery({
    queryKey: ["reviews", productId, sort],
    queryFn: ({ pageParam }) => reviewsOf(productId, sort, pageParam),
    // 순서를 바꾸는 동안 평점과 앞의 목록을 그대로 둔다
    placeholderData: keepPreviousData,
    initialPageParam: FIRST_REVIEWS,
    getNextPageParam: (last, pages) => {
      if (!last.hasNext) {
        return undefined;
      }
      return last.nextCursor ? { cursor: last.nextCursor } : { page: pages.length };
    },
  });
  const loaded = reviews.isSuccess;
  useEffect(() => {
    if (linked && loaded) {
      ref.current?.scrollIntoView();
    }
  }, [linked, loaded]);

  const rating = reviews.data?.pages[0]?.rating;
  // 도움순으로 이어 읽는 사이 순서가 바뀌면 앞쪽 리뷰가 다음 쪽에 또 나올 수 있다
  const items = [
    ...new Map((reviews.data?.pages ?? []).flatMap((p) => p.items).map((r) => [r.id, r])).values(),
  ];

  // 도움순은 그사이 순서가 바뀌었을 수 있다. 읽은 쪽부터 다시 읽어야 경계에서 빠지는 리뷰가 없다
  async function more() {
    if (sort === "helpful" && !(await reviews.refetch()).isSuccess) {
      return;
    }
    await reviews.fetchNextPage();
  }

  async function refresh() {
    await Promise.all(
      [["reviews", productId], ["my-review", productId], ["ratings"]].map((queryKey) =>
        queryClient.invalidateQueries({ queryKey }),
      ),
    );
  }

  return (
    <section
      ref={ref}
      id="reviews"
      aria-labelledby="product-reviews"
      // 붙어 있는 헤더에 제목이 가리지 않게
      className="flex scroll-mt-40 flex-col gap-4 border-t pt-6 md:scroll-mt-28"
    >
      <h2 id="product-reviews" className="text-lg font-semibold">
        리뷰
      </h2>
      {!rating ? (
        reviews.isError ? (
          <LoadError error={reviews.error} retry={() => reviews.refetch()} />
        ) : (
          <ListSkeleton />
        )
      ) : (
        <>
          <RatingSummary rating={rating} />
          <WriteReview productId={productId} open={linked} onChanged={refresh} />
          {items.length > 1 && (
            <div role="group" aria-label="리뷰 순서" className="flex gap-1">
              {SORTS.map(([value, label]) => (
                <Button
                  key={value}
                  type="button"
                  size="sm"
                  variant={sort === value ? "secondary" : "ghost"}
                  aria-pressed={sort === value}
                  onClick={() => setSort(value)}
                >
                  {label}
                </Button>
              ))}
            </div>
          )}
          <ReviewList productId={productId} items={items} />
          {(reviews.isFetchNextPageError || (sort === "helpful" && reviews.isRefetchError)) && (
            <p role="alert" className="text-sm text-destructive">
              리뷰를 더 불러오지 못했습니다. 다시 눌러 주세요.
            </p>
          )}
          {reviews.hasNextPage && (
            <Button
              type="button"
              variant="outline"
              className="self-center"
              disabled={reviews.isFetching}
              onClick={() => void more()}
            >
              리뷰 더 보기
            </Button>
          )}
        </>
      )}
    </section>
  );
}

function RatingSummary({ rating }: { rating: Rating }) {
  if (rating.ratings === 0) {
    return <p className="text-sm text-muted-foreground">아직 리뷰가 없습니다.</p>;
  }
  return (
    <div className="flex flex-col gap-4 rounded-lg border p-4 sm:flex-row sm:items-center sm:gap-10">
      <div className="flex flex-col gap-1">
        <p className="flex items-center gap-3">
          <strong className="text-3xl" data-testid="rating-average">
            {formatRating(rating.average)}
          </strong>
          <Stars value={rating.average} className="text-xl" />
        </p>
        <p className="text-sm text-muted-foreground">
          리뷰 {count(rating.ratings)}개
          {rating.reviews < rating.ratings && ` (글 ${count(rating.reviews)}개)`}
        </p>
      </div>
      <ul aria-label="점수별 리뷰 수" className="flex max-w-sm flex-1 flex-col gap-1 text-sm">
        {rating.counts
          .map((n, i) => ({ score: i + 1, n }))
          .reverse()
          .map(({ score, n }) => (
            <li key={score} className="flex items-center gap-3">
              <span className="w-8 shrink-0">{score}점</span>
              <span aria-hidden className="h-2 flex-1 overflow-hidden rounded-full bg-muted">
                <span
                  className="block h-full rounded-full bg-amber-500"
                  style={{ width: `${(n / rating.ratings) * 100}%` }}
                />
              </span>
              <span className="w-10 shrink-0 text-right text-muted-foreground tabular-nums">
                {count(n)}
              </span>
            </li>
          ))}
      </ul>
    </div>
  );
}

/** 내 리뷰. 산 회원에게만 쓰는 칸이 열리고, 산 적이 있는지는 서버가 주문으로 확인한다 */
function WriteReview({
  productId,
  open,
  onChanged,
}: {
  productId: ProductId;
  open: boolean;
  onChanged: () => Promise<void>;
}) {
  const signedIn = useSignedIn();
  const mine = useQuery({
    queryKey: ["my-review", productId],
    queryFn: () => myReview(productId),
    enabled: signedIn,
  });
  const [editing, setEditing] = useState(open);

  if (!signedIn) {
    return (
      <p className="flex flex-wrap items-center gap-3 text-sm text-muted-foreground">
        이 상품을 산 회원은 로그인하고 리뷰를 쓸 수 있습니다.
        <Button type="button" variant="outline" size="sm" onClick={() => void startLogin(true)}>
          로그인하고 리뷰 쓰기
        </Button>
      </p>
    );
  }
  if (mine.isPending) {
    return null;
  }
  if (mine.isError) {
    return <LoadError error={mine.error} retry={() => mine.refetch()} />;
  }
  const { canWrite, review } = mine.data;
  if (review?.hidden) {
    return (
      <p className="text-sm text-muted-foreground">
        내가 쓴 리뷰를 관리자가 숨겼습니다. 다른 사람에게 보이지 않고 평점에도 들어가지 않습니다.
      </p>
    );
  }
  if (!canWrite) {
    return (
      <p className="text-sm text-muted-foreground">이 상품을 산 회원만 리뷰를 쓸 수 있습니다.</p>
    );
  }
  if (editing) {
    return (
      <ReviewForm
        productId={productId}
        review={review}
        onCancel={() => setEditing(false)}
        onDone={async () => {
          await onChanged();
          setEditing(false);
        }}
      />
    );
  }
  return (
    <div className="flex flex-wrap items-center gap-3">
      <Button type="button" variant="outline" onClick={() => setEditing(true)}>
        {review ? "내 리뷰 고치기" : "리뷰 쓰기"}
      </Button>
      {review && (
        <span className="flex items-center gap-2 text-sm text-muted-foreground">
          내 별점 <Stars value={review.rating} />
        </span>
      )}
    </div>
  );
}

function ReviewList({ productId, items }: { productId: ProductId; items: ProductReview[] }) {
  const authors = [...new Set(items.map((r) => r.userId))];
  const names = useQuery({
    queryKey: ["nicknames", authors],
    // 한 번에 100명까지
    queryFn: async () => {
      const chunks = Array.from({ length: Math.ceil(authors.length / 100) }, (_, i) =>
        nicknames(authors.slice(i * 100, (i + 1) * 100)),
      );
      return Object.assign({}, ...(await Promise.all(chunks))) as Record<string, string>;
    },
    enabled: authors.length > 0,
    placeholderData: (previous) => previous,
  });
  if (items.length === 0) {
    return null;
  }
  return (
    <ul aria-label="리뷰" className="flex flex-col divide-y">
      {items.map((r) => (
        <li key={r.id} className="flex flex-col gap-1 py-4">
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
            <Stars value={r.rating} />
            <span className="font-medium">
              {/* 이름을 못 읽어도 리뷰는 보인다 */}
              {names.data?.[r.userId] ?? (names.isPending ? "" : `회원 #${shortId(r.userId)}`)}
            </span>
            <span className="text-muted-foreground">
              {koreanDate(r.createdAt)}
              {r.edited && " (고침)"}
            </span>
          </div>
          <p className="max-w-prose leading-relaxed break-words whitespace-pre-line">{r.body}</p>
          <HelpfulButton productId={productId} review={r} />
          {r.reply && (
            <div className="mt-2 flex max-w-prose flex-col gap-1 rounded-lg bg-muted p-3 text-sm">
              <p className="flex flex-wrap gap-x-3">
                <span className="font-medium">판매자 답글</span>
                <span className="text-muted-foreground">{koreanDate(r.reply.repliedAt)}</span>
              </p>
              <p className="leading-relaxed break-words whitespace-pre-line">{r.reply.body}</p>
            </div>
          )}
        </li>
      ))}
    </ul>
  );
}
