import { act, cleanup, render } from "@testing-library/react";
import { RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

const scrollTo = vi.fn((_x: number, y: number) => vi.stubGlobal("scrollY", y));

beforeEach(() => {
  vi.stubGlobal("scrollTo", scrollTo);
  vi.stubGlobal("scrollY", 0);
  vi.stubGlobal("fetch", () => Promise.resolve(new Response("", { status: 401 })));
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it("다른 화면으로 가면 맨 위부터 보이고, 뒤로 가면 보던 자리로 돌아온다", async () => {
  const { router } = await import("./app");
  render(<RouterProvider router={router} />);
  // 화면 틀이 다른 두 화면 사이에서도 같다
  await act(() => router.navigate("/privacy"));
  scrollTo(0, 1_400);
  await act(() => router.navigate("/unknown"));
  expect(window.scrollY).toBe(0);

  await act(async () => {
    await router.navigate(-1);
  });
  await vi.waitFor(() => expect(window.scrollY).toBe(1_400));
});
