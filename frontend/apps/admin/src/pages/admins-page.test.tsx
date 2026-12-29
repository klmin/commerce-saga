import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

import { AdminsPage } from "./admins-page";

const id = (n: number) => `01900000-0000-7000-8001-${String(n).padStart(12, "0")}`;

afterEach(() => vi.unstubAllGlobals());

function open(roles: string[]) {
  let granted = false;
  const sent: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string, init?: RequestInit) => {
      const { pathname, searchParams } = new URL(input, "http://localhost");
      if (pathname.endsWith("/admin")) {
        sent.push(`${init?.method} ${pathname}`);
        granted = init?.method === "PUT";
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      const owner = {
        id: id(100),
        loginId: "admin",
        nickname: "느긋한고래1",
        admin: true,
        superAdmin: true,
      };
      const alice = {
        id: id(1),
        loginId: "alice",
        nickname: "명랑한수달2",
        admin: granted,
        superAdmin: false,
      };
      const body = {
        "/api/me": { userId: id(100), loginId: "admin", nickname: "느긋한고래1", roles },
        "/api/admin/users/roles": {
          items: searchParams.get("keyword") ? [alice] : [owner],
          hasNext: false,
        },
        "/api/admin/users/roles/changes": {
          items: granted
            ? [
                {
                  id: 1,
                  user: "alice",
                  granted: true,
                  changedBy: "admin",
                  changedAt: "2026-12-30T00:00:00Z",
                },
              ]
            : [],
          hasNext: false,
        },
      }[pathname];
      return Promise.resolve(Response.json(body ?? {}, { status: body ? 200 : 404 }));
    }),
  );
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <MemoryRouter>
        <AdminsPage />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return sent;
}

it("회원을 찾아 확인한 뒤에만 권한을 주고, 기록이 보인다", async () => {
  const sent = open(["ADMIN", "SUPER_ADMIN", "USER"]);
  // 최고 관리자에게는 버튼이 없다
  const admins = await screen.findByRole("list", { name: "회원" });
  expect(within(admins).getByText(/최고 관리자/)).toBeInTheDocument();
  expect(within(admins).queryByRole("button")).not.toBeInTheDocument();

  fireEvent.change(screen.getByLabelText("회원 찾기"), { target: { value: "ali" } });
  fireEvent.click(screen.getByRole("button", { name: "찾기" }));
  fireEvent.click(await screen.findByRole("button", { name: "alice 권한 주기" }));
  expect(sent).toEqual([]);
  fireEvent.click(
    within(await screen.findByRole("dialog")).getByRole("button", { name: "권한 주기" }),
  );

  expect(await screen.findByRole("button", { name: "alice 권한 빼기" })).toBeInTheDocument();
  expect(await screen.findByRole("list", { name: "바꾼 기록" })).toHaveTextContent(
    "alice 관리자 권한을 줌",
  );
  expect(sent).toEqual([`PUT /api/admin/users/roles/${id(1)}/admin`]);
});

it("일반 관리자에게는 화면이 없다", async () => {
  open(["ADMIN", "USER"]);
  expect(await screen.findByText(/찾을 수 없/)).toBeInTheDocument();
  expect(screen.queryByLabelText("회원 찾기")).not.toBeInTheDocument();
});
