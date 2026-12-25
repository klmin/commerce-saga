import { ApiError } from "@commerce/bff/api";
import { Button } from "@commerce/ui/button";
import { Label } from "@commerce/ui/label";
import { Textarea } from "@commerce/ui/textarea";
import { useMutation } from "@tanstack/react-query";
import { type ReactNode, useId, useState } from "react";

import { deleteReview, MAX_BODY_LENGTH, type MyReview, writeReview } from "@/api/reviews";
import type { ProductId } from "@/lib/products";

const LABELS = ["별로예요", "아쉬워요", "보통이에요", "좋아요", "아주 좋아요"];

/** 별점(필수)과 글(선택). 이미 쓴 리뷰가 있으면 그 내용에서 고친다 */
export function ReviewForm({
  productId,
  review,
  onDone,
  onCancel,
}: {
  productId: ProductId;
  review: MyReview | null;
  onDone: () => unknown;
  onCancel: () => void;
}) {
  const id = useId();
  const [rating, setRating] = useState(review?.rating ?? 0);
  const [body, setBody] = useState(review?.body ?? "");
  const [missing, setMissing] = useState(false);
  const save = useMutation({
    mutationFn: () => writeReview(productId, { rating, body }),
    onSuccess: onDone,
  });
  const remove = useMutation({ mutationFn: () => deleteReview(productId), onSuccess: onDone });
  const pending = save.isPending || remove.isPending;
  const error = save.error ?? remove.error;

  return (
    <form
      aria-label="리뷰 쓰기"
      className="flex flex-col gap-4 rounded-lg border p-4"
      onSubmit={(e) => {
        e.preventDefault();
        setMissing(rating === 0);
        if (rating > 0) {
          remove.reset();
          save.mutate();
        }
      }}
    >
      <fieldset className="flex flex-col gap-1">
        <legend className="mb-1 text-sm font-medium">별점</legend>
        <div className="flex items-center gap-1">
          {LABELS.map((label, i) => (
            <label key={label} className="cursor-pointer">
              <input
                type="radio"
                name={`${id}-rating`}
                className="peer sr-only"
                aria-label={`${i + 1}점`}
                checked={rating === i + 1}
                onChange={() => {
                  setRating(i + 1);
                  setMissing(false);
                }}
              />
              <span
                aria-hidden
                className={`block rounded px-0.5 text-3xl leading-none peer-focus-visible:ring-2 peer-focus-visible:ring-ring ${i < rating ? "text-amber-500" : "text-muted-foreground/30"}`}
              >
                ★
              </span>
            </label>
          ))}
          <span className="ml-2 text-sm text-muted-foreground">{LABELS[rating - 1]}</span>
        </div>
        {missing && <Problem>별점을 골라 주세요.</Problem>}
      </fieldset>
      <div className="flex flex-col gap-1">
        <Label htmlFor={`${id}-body`}>리뷰 (선택)</Label>
        <Textarea
          id={`${id}-body`}
          rows={4}
          maxLength={MAX_BODY_LENGTH}
          placeholder="써 보니 어땠나요? 별점만 남겨도 됩니다."
          value={body}
          onChange={(e) => setBody(e.target.value)}
        />
        <p className="text-xs text-muted-foreground">
          닉네임과 함께 누구에게나 보입니다. 연락처 같은 개인정보는 적지 마세요.{" "}
          {body.length.toLocaleString("ko-KR")}/{MAX_BODY_LENGTH.toLocaleString("ko-KR")}자
        </p>
      </div>
      {error && (
        <Problem>
          {error instanceof ApiError ? error.message : "잠시 뒤 다시 시도해 주세요."}
        </Problem>
      )}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={pending}>
          {review ? "고치기" : "등록"}
        </Button>
        <Button type="button" variant="outline" disabled={pending} onClick={onCancel}>
          닫기
        </Button>
        {review && (
          <Button
            type="button"
            variant="ghost"
            className="ml-auto text-destructive"
            disabled={pending}
            onClick={() => {
              save.reset();
              remove.mutate();
            }}
          >
            리뷰 삭제
          </Button>
        )}
      </div>
    </form>
  );
}

function Problem({ children }: { children: ReactNode }) {
  return (
    <p role="alert" className="text-sm text-destructive">
      {children}
    </p>
  );
}
