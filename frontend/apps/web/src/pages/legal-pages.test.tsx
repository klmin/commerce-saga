import { cleanup, render, screen } from "@testing-library/react";
import { RouterProvider } from "react-router";
import { afterEach, expect, it, vi } from "vitest";

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.resetModules();
  document.head.innerHTML = "";
  window.history.replaceState(null, "", "/");
});

it.each([
  ["/privacy", "개인정보 처리방침"],
  ["/terms", "이용약관"],
])("%s 는 로그인을 확인하지 않고 보인다", async (path, title) => {
  const fetchMock = vi.fn();
  vi.stubGlobal("fetch", fetchMock);
  window.history.replaceState(null, "", path);
  // index.html 처럼 앞 경로를 정해 둔다 (없으면 지금 주소가 앞 경로가 된다)
  document.head.innerHTML = '<base href="/">';
  const { router } = await import("@/app");

  render(<RouterProvider router={router} />);

  expect(await screen.findByRole("heading", { level: 1, name: title })).toBeInTheDocument();
  expect(fetchMock).not.toHaveBeenCalled();
});
