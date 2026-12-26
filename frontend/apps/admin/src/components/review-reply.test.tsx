import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";

import type { AdminReview } from "@/api/reviews";

import { ReviewReplyEditor } from "./review-reply";

const ID = "01900000-0000-7000-8003-000000000001";
const review = (over: Partial<AdminReview> = {}): AdminReview => ({
  id: ID,
  productId: "p",
  userId: "u",
  rating: 4,
  body: "좋아요",
  updatedAt: "2026-12-25T00:00:00Z",
  hidden: false,
  reply: null,
  ...over,
});

let sent: string[];

function open(value: AdminReview, status = 204) {
  sent = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((url: string, init?: RequestInit) => {
      sent.push(`${init?.method} ${url} ${typeof init?.body === "string" ? init.body : ""}`.trim());
      return Promise.resolve(new Response(null, { status }));
    }),
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <ReviewReplyEditor review={value} />
    </QueryClientProvider>,
  );
}

afterEach(() => vi.unstubAllGlobals());

it("답글을 쓰면 저장하고 칸을 닫는다. 빈 글은 저장할 수 없다", async () => {
  open(review());
  fireEvent.click(screen.getByRole("button", { name: "답글 쓰기" }));
  expect(screen.getByRole("button", { name: "저장" })).toBeDisabled();
  fireEvent.change(screen.getByLabelText("답글"), { target: { value: "고맙습니다" } });
  fireEvent.click(screen.getByRole("button", { name: "저장" }));
  expect(await screen.findByRole("button", { name: "답글 쓰기" })).toBeInTheDocument();
  expect(sent).toEqual([`PUT /api/admin/reviews/${ID}/reply {"body":"고맙습니다"}`]);
});

it("저장하지 못하면 쓰던 글을 그대로 둔다", async () => {
  open(review(), 503);
  fireEvent.click(screen.getByRole("button", { name: "답글 쓰기" }));
  fireEvent.change(screen.getByLabelText("답글"), { target: { value: "고맙습니다" } });
  fireEvent.click(screen.getByRole("button", { name: "저장" }));
  await waitFor(() => expect(screen.getByRole("button", { name: "저장" })).toBeEnabled());
  expect(sent).toHaveLength(1);
  expect(screen.getByLabelText("답글")).toHaveValue("고맙습니다");
});

it("쓴 답글은 그 내용에서 고치고 지울 수 있다", async () => {
  open(review({ reply: { body: "고맙습니다", repliedAt: "2026-12-26T00:00:00Z" } }));
  fireEvent.click(screen.getByRole("button", { name: "답글 고치기" }));
  expect(screen.getByLabelText("답글")).toHaveValue("고맙습니다");
  fireEvent.click(screen.getByRole("button", { name: "닫기" }));
  fireEvent.click(screen.getByRole("button", { name: "답글 지우기" }));
  await waitFor(() => expect(sent).toEqual([`DELETE /api/admin/reviews/${ID}/reply`]));
});

it("글이 없는 평가에는 답글을 쓸 수 없고, 글을 지우기 전에 단 답글은 지울 수만 있다", () => {
  open(review({ body: "" }));
  expect(screen.queryByRole("button")).not.toBeInTheDocument();
  cleanup();

  open(review({ body: "", reply: { body: "고맙습니다", repliedAt: "2026-12-26T00:00:00Z" } }));
  expect(screen.getAllByRole("button").map((b) => b.textContent)).toEqual(["답글 지우기"]);
});
