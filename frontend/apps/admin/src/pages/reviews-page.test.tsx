import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import { ReviewsPage } from "./reviews-page";

const id = (n: number) => `01900000-0000-7000-8000-${String(n).padStart(12, "0")}`;

afterEach(() => vi.unstubAllGlobals());

it("별점만 남긴 평가까지 보이고, 숨기면 숨김 표시와 다시 보이기 버튼으로 바뀐다", async () => {
  const hidden = new Set<string>();
  const sent: string[] = [];
  const reply = { body: "죄송합니다", repliedAt: "2026-12-26T00:00:00Z" };
  const review = (n: number, body: string) => ({
    id: id(n),
    productId: id(10),
    userId: id(20),
    rating: n,
    body,
    updatedAt: "2026-12-25T00:00:00Z",
    hidden: hidden.has(id(n)),
    reply: n === 1 ? reply : null,
  });
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string, init?: RequestInit) => {
      const { pathname } = new URL(input, "http://localhost");
      if (pathname.endsWith("/hidden")) {
        const method = init?.method ?? "GET";
        sent.push(method);
        if (method === "PUT") {
          hidden.add(id(1));
        } else {
          hidden.delete(id(1));
        }
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      const body = {
        "/api/admin/reviews": { items: [review(1, "나쁜 말"), review(5, "")], hasNext: false },
        "/api/admin/users": { [id(20)]: { loginId: "buyer1", nickname: "단골" } },
        "/api/products": { items: [{ id: id(10), name: "무선 키보드" }] },
      }[pathname];
      return Promise.resolve(Response.json(body ?? {}, { status: body ? 200 : 404 }));
    }),
  );
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter>
        <ReviewsPage />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  const [bad, starsOnly] = within(await screen.findByRole("list", { name: "리뷰" })).getAllByRole(
    "listitem",
  );
  expect(await within(bad).findByText("무선 키보드")).toBeInTheDocument();
  expect(await within(bad).findByText(/^단골 ·/)).toBeInTheDocument();
  expect(within(starsOnly).getByText("별점만 남긴 평가")).toBeInTheDocument();
  expect(within(starsOnly).getByRole("img", { name: "5점 만점에 5.0점" })).toBeInTheDocument();

  // 글이 없는 평가에는 답글을 달지 않는다
  expect(within(bad).getByText("죄송합니다")).toBeInTheDocument();
  expect(within(starsOnly).queryByRole("button", { name: /답글/ })).not.toBeInTheDocument();

  fireEvent.click(within(bad).getByRole("button", { name: "숨기기" }));
  expect(await within(bad).findByText("숨김")).toBeInTheDocument();
  fireEvent.click(await within(bad).findByRole("button", { name: "다시 보이기" }));
  expect(await within(bad).findByRole("button", { name: "숨기기" })).toBeInTheDocument();
  expect(sent).toEqual(["PUT", "DELETE"]);
});
