import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { PostsPage } from "./posts-page";

const POST = "01900000-0000-7000-8005-000000000003";
const COUPON = "01900000-0000-7000-8004-000000000003";

let post: Record<string, unknown>;
let coupons: () => Response;
let open: () => void;
let sent: { method: string; path: string; body: unknown }[];

beforeEach(() => {
  sent = [];
  post = {
    id: POST,
    placement: "EVENT",
    title: "선착순 쿠폰",
    description: "먼저 받는 100명",
    couponId: COUPON,
    linkPath: null,
    tone: null,
    enabled: true,
    sortOrder: 30,
    startsAt: "2026-12-01T00:00:00Z",
    endsAt: "2099-01-01T00:00:00Z",
  };
  const coupon = {
    id: COUPON,
    name: "선착순 100명 쿠폰",
    discountAmount: 5_000,
    minOrderAmount: 50_000,
    totalQuantity: 100,
    issuedQuantity: 0,
    usedQuantity: 0,
    issueStartsAt: "2026-12-01T00:00:00Z",
    issueEndsAt: "2028-01-01T00:00:00Z",
    expiresAt: "2028-02-01T00:00:00Z",
    createdAt: "2026-12-01T00:00:00Z",
  };
  coupons = () => Response.json([coupon]);
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string, init?: RequestInit) => {
      const { pathname } = new URL(input, "http://localhost");
      const method = init?.method ?? "GET";
      if (method !== "GET") {
        const body = JSON.parse(String(init?.body)) as Record<string, unknown>;
        sent.push({ method, path: pathname, body });
        post = { ...post, ...body };
        return Promise.resolve(
          pathname.endsWith("/enabled") ? new Response(null, { status: 204 }) : Response.json(post),
        );
      }
      return Promise.resolve(pathname === "/api/admin/coupons" ? coupons() : Response.json([post]));
    }),
  );
  open = () =>
    render(
      <QueryClientProvider
        client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
      >
        <PostsPage />
      </QueryClientProvider>,
    );
});

afterEach(() => vi.unstubAllGlobals());

const row = async () =>
  within(await screen.findByRole("list", { name: "게시물 목록" })).getByRole("listitem");

it("끄면 꺼짐으로 바뀐다", async () => {
  open();
  expect(await row()).toHaveTextContent("보이는 중");
  fireEvent.click(screen.getByRole("button", { name: "선착순 쿠폰 끄기" }));
  expect(await screen.findByRole("button", { name: "선착순 쿠폰 켜기" })).toBeInTheDocument();
  expect(await row()).toHaveTextContent("꺼짐");
  expect(sent).toEqual([
    { method: "PUT", path: `/api/admin/posts/${POST}/enabled`, body: { enabled: false } },
  ]);
});

it("제목만 고치면 쿠폰과 기간은 그대로 보낸다", async () => {
  open();
  await row();
  fireEvent.click(screen.getByRole("button", { name: "선착순 쿠폰 고치기" }));
  const form = screen.getByRole("form", { name: "선착순 쿠폰 고치기" });
  await waitFor(() => expect(within(form).getByLabelText("쿠폰")).toHaveValue(COUPON));
  fireEvent.change(within(form).getByLabelText("제목"), { target: { value: "새 제목" } });
  fireEvent.click(within(form).getByRole("button", { name: "저장" }));

  expect(await screen.findByText("새 제목")).toBeInTheDocument();
  expect(sent).toEqual([
    {
      method: "PUT",
      path: `/api/admin/posts/${POST}`,
      body: {
        placement: "EVENT",
        title: "새 제목",
        description: "먼저 받는 100명",
        couponId: COUPON,
        linkPath: null,
        tone: null,
        sortOrder: 30,
        startsAt: "2026-12-01T00:00:00Z",
        endsAt: "2099-01-01T00:00:00Z",
      },
    },
  ]);
});

it.each([
  ["못 읽어도", () => new Response("", { status: 503 })],
  ["읽었는데 연결된 쿠폰이 없어도", () => Response.json([])],
])("쿠폰 목록을 %s 저장하면 쿠폰 연결은 그대로다", async (_, response) => {
  coupons = response;
  open();
  await row();
  fireEvent.click(screen.getByRole("button", { name: "선착순 쿠폰 고치기" }));
  const form = screen.getByRole("form", { name: "선착순 쿠폰 고치기" });
  await waitFor(() => expect(within(form).queryByText("불러오는 중...")).not.toBeInTheDocument());
  fireEvent.click(within(form).getByRole("button", { name: "저장" }));
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0].body).toMatchObject({ couponId: COUPON });
});

it("달력에서 끝나는 날을 고르면 그날 밤까지로 보낸다", async () => {
  post = { ...post, startsAt: "2026-12-09T15:00:00Z", endsAt: "2026-12-20T15:00:00Z" };
  open();
  fireEvent.click(await screen.findByRole("button", { name: "선착순 쿠폰 고치기" }));
  const form = screen.getByRole("form", { name: "선착순 쿠폰 고치기" });
  fireEvent.click(within(form).getByRole("button", { name: /^끝나는 날 2026년 12월 20일/ }));

  const calendar = await screen.findByRole("dialog", { name: "끝나는 날 고르기" });
  // 시작하는 날보다 앞은 고를 수 없다
  expect(within(calendar).getByRole("button", { name: /12월 9일/ })).toBeDisabled();
  fireEvent.click(within(calendar).getByRole("button", { name: /12월 25일/ }));
  expect(
    await within(form).findByRole("button", { name: /^끝나는 날 2026년 12월 25일/ }),
  ).toBeInTheDocument();

  fireEvent.click(within(form).getByRole("button", { name: "저장" }));
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0].body).toMatchObject({
    startsAt: "2026-12-09T15:00:00Z",
    endsAt: "2026-12-25T15:00:00.000Z",
  });
});

it("공지를 고르면 쿠폰·주소·배경색 칸이 없고, 팝업에는 주소만 있다", async () => {
  open();
  await row();
  const form = screen.getByRole("form", { name: "게시물 올리기" });
  fireEvent.click(within(form).getByRole("radio", { name: "팝업" }));
  expect(within(form).getByLabelText("누르면 갈 주소")).toHaveValue("");
  expect(within(form).queryByRole("group", { name: "배경색" })).not.toBeInTheDocument();

  fireEvent.click(within(form).getByRole("radio", { name: "공지" }));
  expect(within(form).queryByLabelText("누르면 갈 주소")).not.toBeInTheDocument();
  expect(within(form).queryByLabelText("쿠폰")).not.toBeInTheDocument();
  fireEvent.change(within(form).getByLabelText("제목"), { target: { value: "점검 안내" } });
  fireEvent.click(within(form).getByRole("button", { name: "올리기" }));
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0].body).toMatchObject({ placement: "NOTICE", title: "점검 안내", linkPath: null });
});
