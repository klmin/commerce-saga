import { SessionReady, useMe } from "@commerce/bff/session";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";

const fetchMock = vi.fn();

afterEach(() => vi.unstubAllGlobals());

function Name() {
  return <p>{useMe().data?.nickname}</p>;
}

it("뒤로 가기로 되살아난 화면은 바꾼 닉네임을 다시 읽는다", async () => {
  let nickname = "느긋한고래4821";
  fetchMock.mockImplementation(() =>
    Promise.resolve(
      new Response(JSON.stringify({ userId: "u-1", nickname, roles: ["USER"] }), {
        headers: { "Content-Type": "application/json" },
      }),
    ),
  );
  vi.stubGlobal("fetch", fetchMock);
  render(
    <QueryClientProvider client={new QueryClient()}>
      <SessionReady>
        <Name />
      </SessionReady>
    </QueryClientProvider>,
  );
  expect(await screen.findByText("느긋한고래4821")).toBeInTheDocument();

  nickname = "푸른고래";
  window.dispatchEvent(new PageTransitionEvent("pageshow", { persisted: false }));
  expect(fetchMock).toHaveBeenCalledTimes(1);
  window.dispatchEvent(new PageTransitionEvent("pageshow", { persisted: true }));
  expect(await screen.findByText("푸른고래")).toBeInTheDocument();
});
