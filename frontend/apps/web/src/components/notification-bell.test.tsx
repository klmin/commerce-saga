import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { NotificationBell } from "@/components/notification-bell";

const ORDER = "01900000-0000-7000-8002-000000000001";
const PRODUCT = "01900000-0000-7000-8000-000000000002";

type Item = { id: string; readAt: string | null; orderId?: string; productId?: string };

let items: Item[];
let count: number;
let status: number;
let requests: string[];

const json = (body: unknown) => new Response(JSON.stringify(body));

beforeEach(() => {
  items = [
    { id: "n3", readAt: null, productId: PRODUCT },
    { id: "n2", readAt: null, orderId: ORDER },
    { id: "n1", readAt: "2027-01-01T00:00:00Z", orderId: ORDER },
  ];
  count = 2;
  status = 200;
  requests = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      requests.push(`${method} ${path}`);
      if (status !== 200) {
        return Promise.resolve(new Response("", { status }));
      }
      if (method === "PUT") {
        const one = items.find((n) => path === `/api/notifications/${n.id}/read`);
        for (const n of one ? [one] : items) {
          n.readAt ??= "2027-01-02T00:00:00Z";
        }
        count = items.filter((n) => n.readAt === null).length;
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      if (path.endsWith("/unread-count")) {
        return Promise.resolve(json({ count }));
      }
      if (path.startsWith("/api/notifications/me")) {
        return Promise.resolve(
          json(
            items.map((n) => ({
              orderId: null,
              productId: null,
              type: n.productId ? "RestockAvailable" : "OrderCompleted",
              message: `알림 내용 ${n.id}`,
              createdAt: "2027-01-01T00:00:00Z",
              ...n,
            })),
          ),
        );
      }
      return Promise.resolve(json({ items: [] }));
    }),
  );
});

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

function open() {
  const router = createMemoryRouter([{ path: "*", element: <NotificationBell /> }]);
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}

const counts = () => requests.filter((r) => r.endsWith("/unread-count")).length;
const puts = () => requests.filter((r) => r.startsWith("PUT"));

it.each([
  [0, "알림", null],
  [3, "알림 (안 읽음 3개)", "3"],
  [100, "알림 (안 읽음 99+개)", "99+"],
])("안 읽은 알림이 %i개면 '%s'", async (n, name, badge) => {
  count = n;
  open();
  const bell = await screen.findByRole("button", { name });
  await waitFor(() => expect(counts()).toBe(1));
  expect(bell).toHaveTextContent(badge ?? /^$/);
});

it("열기만 해서는 읽음이 되지 않고, 알림을 누르면 읽음이 되고 그 상품으로 간다", async () => {
  const user = userEvent.setup();
  const router = open();
  await user.click(await screen.findByRole("button", { name: "알림 (안 읽음 2개)" }));
  const item = await screen.findByRole("menuitem", { name: /안 읽음\s*알림 내용 n3/ });
  expect(screen.getByRole("menuitem", { name: /알림 내용 n1/ })).not.toHaveTextContent("안 읽음");
  expect(puts()).toEqual([]);

  await user.click(item);
  expect(router.state.location.pathname).toBe(`/products/${PRODUCT}`);
  expect(await screen.findByRole("button", { name: "알림 (안 읽음 1개)" })).toBeInTheDocument();
  expect(puts()).toEqual(["PUT /api/notifications/n3/read"]);
});

it("키보드로 이미 읽은 알림을 열면 이동만 한다", async () => {
  const user = userEvent.setup();
  const router = open();
  (await screen.findByRole("button", { name: "알림 (안 읽음 2개)" })).focus();
  await user.keyboard("{Enter}");
  await screen.findByRole("menuitem", { name: /알림 내용 n1/ });
  screen.getByRole("menuitem", { name: /알림 내용 n1/ }).focus();
  await user.keyboard("{Enter}");
  expect(router.state.location.pathname).toBe(`/orders/${ORDER}`);
  expect(puts()).toEqual([]);
});

it("모두 읽음은 보이는 가장 최근 알림까지 바꾸고 목록을 열어 둔다", async () => {
  const user = userEvent.setup();
  open();
  await user.click(await screen.findByRole("button", { name: "알림 (안 읽음 2개)" }));
  await screen.findByRole("menuitem", { name: /알림 내용 n3/ });
  await user.click(screen.getByRole("menuitem", { name: "모두 읽음" }));
  const menu = screen.getByRole("menu");
  await waitFor(() => expect(within(menu).queryByText("안 읽음")).not.toBeInTheDocument());
  expect(puts()).toEqual(["PUT /api/notifications/me/read?lastId=n3"]);
  expect(within(menu).getByRole("menuitem", { name: "전체 보기" })).toHaveAttribute(
    "href",
    "/notifications",
  );
});

it("화면을 옮기거나 창으로 돌아오거나 1분이 지나면 개수를 다시 읽는다", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  const router = open();
  await waitFor(() => expect(counts()).toBe(1));
  await screen.findByRole("button", { name: "알림 (안 읽음 2개)" });
  await act(() => router.navigate("/cart"));
  await waitFor(() => expect(counts()).toBe(2));
  fireEvent(window, new Event("visibilitychange"));
  await waitFor(() => expect(counts()).toBe(3));
  await act(() => vi.advanceTimersByTimeAsync(60_000));
  await waitFor(() => expect(counts()).toBe(4));
});

// 배포 중인 옛 서버(404), 끝난 세션(401)
it.each([401, 404])("개수를 읽지 못해도(%i) 종은 숫자 없이 그대로다", async (failure) => {
  status = failure;
  open();
  await waitFor(() => expect(counts()).toBe(1));
  expect(screen.getByRole("button", { name: "알림" })).toBeInTheDocument();
});
