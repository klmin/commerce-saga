import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { Textarea } from "@commerce/ui/textarea";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { type AdminReview, deleteReply, MAX_REPLY_LENGTH, saveReply } from "@/api/reviews";
import { failureMessage, formatTime } from "@/lib/format";

/** 리뷰 하나의 판매자 답글: 보기, 쓰기, 고치기, 지우기 (ADR 0053). 글이 없는 평가에는 새로 쓸 수 없다 */
export function ReviewReplyEditor({ review }: { review: AdminReview }) {
  const queryClient = useQueryClient();
  // null 이면 쓰는 칸을 닫은 상태
  const [draft, setDraft] = useState<string | null>(null);
  const change = useMutation({
    mutationFn: (body: string | null) =>
      body === null ? deleteReply(review.id) : saveReply(review.id, body),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["reviews"] });
      setDraft(null);
    },
    onError: (e) => showError(failureMessage(e)),
  });

  if (draft !== null) {
    return (
      <form
        aria-label="판매자 답글"
        className="mt-2 flex flex-col gap-2"
        onSubmit={(e) => {
          e.preventDefault();
          change.mutate(draft);
        }}
      >
        <Textarea
          aria-label="답글"
          rows={3}
          maxLength={MAX_REPLY_LENGTH}
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
        />
        <div className="flex gap-2">
          <Button type="submit" size="sm" disabled={change.isPending || !draft.trim()}>
            저장
          </Button>
          <Button
            type="button"
            size="sm"
            variant="outline"
            disabled={change.isPending}
            onClick={() => setDraft(null)}
          >
            닫기
          </Button>
        </div>
      </form>
    );
  }
  if (!review.reply) {
    return review.body ? (
      <Button
        type="button"
        size="sm"
        variant="outline"
        className="mt-1 self-start"
        onClick={() => setDraft("")}
      >
        답글 쓰기
      </Button>
    ) : null;
  }
  const { body, repliedAt } = review.reply;
  return (
    <div className="mt-2 flex flex-col gap-1 rounded-lg bg-muted p-3">
      <p className="text-xs text-muted-foreground">판매자 답글 · {formatTime(repliedAt)}</p>
      <p className="break-words whitespace-pre-line">{body}</p>
      <div className="flex flex-wrap gap-2">
        {review.body && (
          <Button type="button" size="sm" variant="outline" onClick={() => setDraft(body)}>
            답글 고치기
          </Button>
        )}
        <Button
          type="button"
          size="sm"
          variant="ghost"
          className="text-destructive"
          disabled={change.isPending}
          onClick={() => change.mutate(null)}
        >
          답글 지우기
        </Button>
      </div>
    </div>
  );
}
