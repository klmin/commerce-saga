import { browser } from "@commerce/bff/api";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, expect, it, type Mock, vi } from "vitest";

import { ProductReviews } from "./product-reviews";

const PRODUCT = "01900000-0000-7000-8000-000000000002";
const ME = "01900000-0000-7000-8001-000000000001";

let signedIn: boolean;
let mine: { canWrite: boolean; review: unknown };
let writes: string[];
let items: unknown[];
let helpfuls: string[];
let helpfulStatus: number;
let sorts: (string | null)[];
let failNames: boolean;
let scroll: Mock<Element["scrollIntoView"]>;

const summary = { average: 4.333, ratings: 3, reviews: 1, counts: [0, 0, 1, 0, 2] };

function serve(input: string, init?: RequestInit): Response {
  const { pathname, searchParams } = new URL(input, "http://localhost");
  const method = init?.method ?? "GET";
  if (pathname === "/api/me") {
    return signedIn
      ? Response.json({ userId: ME, nickname: "나", roles: ["USER"] })
      : new Response("", { status: 401 });
  }
  if (pathname === `/api/reviews/me/${PRODUCT}/helpful`) {
    return Response.json({ reviewIds: helpfuls });
  }
  if (pathname.endsWith("/helpful")) {
    writes.push(`${method} ${pathname}`);
    return new Response(null, { status: helpfulStatus });
  }
  if (pathname === "/api/reviews") {
    sorts.push(searchParams.get("sort"));
    return Response.json({ rating: { productId: PRODUCT, ...summary }, items, hasNext: false });
  }
  if (pathname === "/api/users/nicknames") {
    return failNames ? new Response("", { status: 503 }) : Response.json({ [ME]: "단골" });
  }
  if (pathname === `/api/reviews/me/${PRODUCT}`) {
    if (method === "GET") {
      return Response.json(mine);
    }
    writes.push(`${method} ${typeof init?.body === "string" ? init.body : ""}`);
    if (method === "DELETE") {
      mine = { canWrite: true, review: null };
      return new Response(null, { status: 204 });
    }
    mine = { canWrite: true, review: { rating: 4, body: "좋아요", hidden: false } };
    return Response.json({ rating: 4, body: "좋아요", hidden: false });
  }
  return new Response("", { status: 404 });
}

function open(path = `/products/${PRODUCT}`) {
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter initialEntries={[path]}>
        <ProductReviews productId={PRODUCT} />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  signedIn = true;
  mine = { canWrite: true, review: null };
  writes = [];
  failNames = false;
  helpfuls = [];
  helpfulStatus = 204;
  sorts = [];
  items = [
    {
      id: "01900000-0000-7000-8003-000000000001",
      userId: ME,
      rating: 5,
      body: "튼튼해요",
      createdAt: "2026-12-25T00:00:00Z",
      edited: true,
    },
  ];
  scroll = vi.fn<Element["scrollIntoView"]>();
  Element.prototype.scrollIntoView = scroll;
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string, init?: RequestInit) => Promise.resolve(serve(input, init))),
  );
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it("평균·리뷰 수와 점수별 분포, 닉네임이 붙은 리뷰가 보인다", async () => {
  open();
  expect(await screen.findByTestId("rating-average")).toHaveTextContent("4.3");
  expect(screen.getByText("리뷰 3개 (글 1개)")).toBeInTheDocument();
  const counts = within(screen.getByRole("list", { name: "점수별 리뷰 수" }));
  expect(counts.getAllByRole("listitem").map((li) => li.textContent)).toEqual([
    "5점2",
    "4점0",
    "3점1",
    "2점0",
    "1점0",
  ]);
  const review = within(screen.getByRole("list", { name: "리뷰" }));
  expect(await review.findByText("단골")).toBeInTheDocument();
  expect(review.getByText("튼튼해요")).toBeInTheDocument();
  expect(review.getByText(/고침/)).toBeInTheDocument();
});

it("판매자 답글은 그 리뷰 아래에 보인다", async () => {
  items = [
    {
      ...(items[0] as object),
      reply: { body: "고맙습니다", repliedAt: "2026-12-26T00:00:00Z" },
    },
    { ...others(0), reply: null },
  ];
  open();
  const [answered, plain] = within(await screen.findByRole("list", { name: "리뷰" })).getAllByRole(
    "listitem",
  );
  expect(within(answered).getByText("판매자 답글")).toBeInTheDocument();
  expect(within(answered).getByText("고맙습니다")).toBeInTheDocument();
  expect(within(plain).queryByText("판매자 답글")).not.toBeInTheDocument();
});

it("닉네임을 못 읽어도 리뷰는 보인다", async () => {
  failNames = true;
  open();
  expect(await screen.findByText("회원 #00000001")).toBeInTheDocument();
  expect(screen.getByText("튼튼해요")).toBeInTheDocument();
});

it("별점을 골라야 등록되고, 쓴 뒤에는 고치고 지울 수 있다", async () => {
  open(`/products/${PRODUCT}#reviews`);
  // 주문 내역에서 오면 쓰는 칸이 열려 있고 그 자리로 간다
  fireEvent.click(await screen.findByRole("button", { name: "등록" }));
  expect(screen.getByRole("alert")).toHaveTextContent("별점을 골라 주세요.");
  expect(writes).toEqual([]);
  expect(scroll).toHaveBeenCalled();

  fireEvent.click(screen.getByRole("radio", { name: "4점" }));
  fireEvent.change(screen.getByLabelText("리뷰 (선택)"), { target: { value: "좋아요" } });
  fireEvent.click(screen.getByRole("button", { name: "등록" }));
  fireEvent.click(await screen.findByRole("button", { name: "내 리뷰 고치기" }));
  expect(screen.getByRole("radio", { name: "4점" })).toBeChecked();
  expect(screen.getByLabelText("리뷰 (선택)")).toHaveValue("좋아요");

  fireEvent.click(screen.getByRole("button", { name: "리뷰 삭제" }));
  expect(await screen.findByRole("button", { name: "리뷰 쓰기" })).toBeInTheDocument();
  expect(writes).toEqual(['PUT {"rating":4,"body":"좋아요"}', "DELETE "]);
});

it("산 적이 없거나 숨겨진 리뷰면 쓰는 칸 대신 이유를 보인다", async () => {
  mine = { canWrite: false, review: null };
  open(`/products/${PRODUCT}#reviews`);
  expect(await screen.findByText("이 상품을 산 회원만 리뷰를 쓸 수 있습니다.")).toBeInTheDocument();
  expect(screen.queryByRole("form", { name: "리뷰 쓰기" })).not.toBeInTheDocument();
});

it("관리자가 숨긴 내 리뷰는 고칠 수 없다", async () => {
  mine = { canWrite: false, review: { rating: 1, body: "x", hidden: true } };
  open();
  expect(await screen.findByText(/관리자가 숨겼습니다/)).toBeInTheDocument();
  expect(screen.queryByRole("button", { name: /고치기/ })).not.toBeInTheDocument();
});

it("로그인하지 않았으면 내 리뷰를 읽지 않고 로그인으로 안내한다", async () => {
  signedIn = false;
  const assign = vi.spyOn(browser, "assign").mockImplementation(() => {});
  open();
  fireEvent.click(await screen.findByRole("button", { name: "로그인하고 리뷰 쓰기" }));
  await waitFor(() => expect(assign).toHaveBeenCalled());
  expect(vi.mocked(fetch).mock.calls.map(([url]) => url)).not.toContain(
    `/api/reviews/me/${PRODUCT}`,
  );
});

const OTHERS = "01900000-0000-7000-8003-000000000002";
const others = (helpful: number) => ({
  id: OTHERS,
  userId: "01900000-0000-7000-8001-000000000002",
  rating: 4,
  body: "가벼워요",
  createdAt: "2026-12-24T00:00:00Z",
  edited: false,
  helpful,
});

it("도움돼요를 누르면 수가 늘고 다시 누르면 취소된다. 내 리뷰에는 수만 보인다", async () => {
  items = [{ ...(items[0] as object), helpful: 3 }, others(1)];
  open();
  const button = await screen.findByRole("button", { name: "도움돼요 1" });
  await waitFor(() => expect(button).toBeEnabled());
  expect(screen.getByText("도움돼요 3").tagName).toBe("P");
  fireEvent.click(button);
  const pressed = await screen.findByRole("button", { name: "도움돼요 2", pressed: true });
  fireEvent.click(pressed);
  await screen.findByRole("button", { name: "도움돼요 1", pressed: false });
  expect(writes).toEqual([
    `PUT /api/reviews/${OTHERS}/helpful`,
    `DELETE /api/reviews/${OTHERS}/helpful`,
  ]);
});

it("전에 누른 리뷰는 눌린 채로 보이고, 실패하면 그대로 둔다", async () => {
  items = [others(1)];
  helpfuls = [OTHERS];
  helpfulStatus = 503;
  open();
  const button = await screen.findByRole("button", { name: "도움돼요 1", pressed: true });
  fireEvent.click(button);
  await waitFor(() => expect(writes).toHaveLength(1));
  await waitFor(() => expect(button).toBeEnabled());
  expect(button).toHaveAttribute("aria-pressed", "true");
  expect(button).toHaveTextContent("도움돼요 1");
});

it("도움순으로 바꾸면 그 순서로 다시 읽고 평점은 그대로 보인다", async () => {
  items = [...items, others(1)];
  open();
  fireEvent.click(await screen.findByRole("button", { name: "도움순" }));
  expect(screen.getByTestId("rating-average")).toBeInTheDocument();
  await waitFor(() => expect(sorts).toEqual(["latest", "helpful"]));
  expect(screen.getByRole("button", { name: "도움순" })).toHaveAttribute("aria-pressed", "true");
});

it("최신순은 앞 응답의 cursor 로 이어 읽는다", async () => {
  const review = (n: number) => ({
    ...others(0),
    id: `01900000-0000-7000-8003-00000000002${n}`,
    body: `리뷰 ${n}`,
  });
  const cursors: (string | null)[] = [];
  vi.mocked(fetch).mockImplementation((input, init) => {
    const { pathname, searchParams } = new URL(input as string, "http://localhost");
    if (pathname !== "/api/reviews") {
      return Promise.resolve(serve(input as string, init));
    }
    const cursor = searchParams.get("cursor");
    cursors.push(cursor);
    return Promise.resolve(
      Response.json({
        rating: { productId: PRODUCT, ...summary },
        items: cursor ? [review(3)] : [review(1), review(2)],
        hasNext: !cursor,
        nextCursor: cursor ? null : "2026-12-01T00:00:00Z_2",
      }),
    );
  });
  open();
  fireEvent.click(await screen.findByRole("button", { name: "리뷰 더 보기" }));
  expect(await screen.findByText("리뷰 3")).toBeInTheDocument();
  expect(screen.getAllByText(/^리뷰 \d$/)).toHaveLength(3);
  expect(cursors).toEqual([null, "2026-12-01T00:00:00Z_2"]);
  expect(screen.queryByRole("button", { name: "리뷰 더 보기" })).not.toBeInTheDocument();
});

it("도움순에서 취소해 순서가 바뀌어도 더 보면 빠지는 리뷰가 없다", async () => {
  const review = (n: number, helpful: number) => ({
    ...others(helpful),
    id: `01900000-0000-7000-8003-00000000001${n}`,
    body: `리뷰 ${n}`,
  });
  let ranked = [review(1, 5), review(2, 2), review(3, 1)];
  let failing = false;
  helpfuls = [review(2, 2).id];
  vi.mocked(fetch).mockImplementation((input, init) => {
    const { pathname, searchParams } = new URL(input as string, "http://localhost");
    if (pathname !== "/api/reviews") {
      return Promise.resolve(serve(input as string, init));
    }
    if (failing) {
      return Promise.resolve(new Response("", { status: 503 }));
    }
    const from = Number(searchParams.get("page") ?? 0) * 2;
    return Promise.resolve(
      Response.json({
        rating: { productId: PRODUCT, ...summary },
        items: ranked.slice(from, from + 2),
        hasNext: from + 2 < ranked.length,
      }),
    );
  });
  open();
  fireEvent.click(await screen.findByRole("button", { name: "도움순" }));
  const pressed = await screen.findByRole("button", { name: "도움돼요 2", pressed: true });
  await waitFor(() => expect(pressed).toBeEnabled());
  fireEvent.click(pressed);
  await screen.findByRole("button", { name: "도움돼요 1", pressed: false });

  // 서버에서는 리뷰 3 이 첫 쪽으로 올라온다
  ranked = [review(1, 5), review(3, 1), review(2, 1)];
  failing = true;
  fireEvent.click(screen.getByRole("button", { name: "리뷰 더 보기" }));
  expect(await screen.findByText(/리뷰를 더 불러오지 못했습니다/)).toBeInTheDocument();
  expect(screen.getByText("리뷰 2")).toBeInTheDocument();

  failing = false;
  fireEvent.click(screen.getByRole("button", { name: "리뷰 더 보기" }));
  await waitFor(() =>
    expect(screen.getAllByText(/^리뷰 \d$/).map((p) => p.textContent)).toEqual([
      "리뷰 1",
      "리뷰 3",
      "리뷰 2",
    ]),
  );
});

it("로그인하지 않고 도움돼요를 누르면 로그인으로 가고 내가 누른 것은 읽지 않는다", async () => {
  signedIn = false;
  items = [others(1)];
  const assign = vi.spyOn(browser, "assign").mockImplementation(() => {});
  open();
  fireEvent.click(await screen.findByRole("button", { name: "도움돼요 1" }));
  await waitFor(() => expect(assign).toHaveBeenCalled());
  expect(writes).toEqual([]);
  expect(vi.mocked(fetch).mock.calls.map(([url]) => url)).not.toContain(
    `/api/reviews/me/${PRODUCT}/helpful`,
  );
});
