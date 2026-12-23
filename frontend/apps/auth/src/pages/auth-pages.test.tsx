import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { routerBasename } from "@/lib/base";
import { RegisterPage } from "./register-page";
import { SignInPage } from "./signin-page";

function renderAt(path: string, goTo: (url: string) => void = vi.fn()) {
  const router = createMemoryRouter(
    [
      { path: "/signin", element: <SignInPage goTo={goTo} /> },
      { path: "/register", element: <RegisterPage /> },
    ],
    { initialEntries: [path] },
  );
  return render(<RouterProvider router={router} />);
}

const fetchMock = vi.fn();

beforeEach(() => {
  fetchMock.mockReset();
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

/** csrf 는 토큰, sessions(로그인 확인)는 signedIn 이면 200 아니면 401 */
function csrfOk({ signedIn = false, emailVerification = false } = {}) {
  fetchMock.mockImplementation((url: string) =>
    Promise.resolve(
      url === "sessions"
        ? new Response(signedIn ? "[]" : "", { status: signedIn ? 200 : 401 })
        : new Response(
            JSON.stringify({
              parameterName: "_csrf",
              headerName: "X-CSRF-TOKEN",
              token: "t-1",
              emailVerification,
            }),
            {
              status: 200,
              headers: { "Content-Type": "application/json" },
            },
          ),
    ),
  );
}

describe("로그인 화면", () => {
  it("CSRF 토큰을 받으면 숨은 필드에 넣고 상대 경로 login 으로 폼 POST 한다", async () => {
    csrfOk();
    const { container } = renderAt("/signin");
    const submit = screen.getByRole("button", { name: "로그인" });
    expect(submit).toBeDisabled();

    await waitFor(() => expect(submit).toBeEnabled());
    const form = container.querySelector("form")!;
    expect(form.getAttribute("method")).toBe("post");
    expect(form.getAttribute("action")).toBe("login");
    const hidden = form.querySelector<HTMLInputElement>('input[type="hidden"]')!;
    expect(hidden.name).toBe("_csrf");
    expect(hidden.value).toBe("t-1");
    expect(screen.getByLabelText("아이디")).toHaveAttribute("name", "username");
    expect(screen.getByLabelText("비밀번호")).toHaveAttribute("name", "password");
    // 상대 경로: <base href> 기준 (경로 방식이면 /auth/csrf)
    expect(fetchMock).toHaveBeenCalledWith(
      "csrf",
      expect.objectContaining({ credentials: "same-origin" }),
    );
  });

  it("이미 로그인한 브라우저는 로그인 창 대신 GET login 으로 보낸다 (역할로 고른 앱)", async () => {
    csrfOk({ signedIn: true });
    const goTo = vi.fn();
    renderAt("/signin", goTo);
    await waitFor(() => expect(goTo).toHaveBeenCalledWith("login"));
    expect(fetchMock).toHaveBeenCalledWith(
      "sessions",
      expect.objectContaining({ credentials: "same-origin" }),
    );
  });

  it("로그인하지 않았거나 확인하지 못하면 폼 그대로", async () => {
    csrfOk();
    const goTo = vi.fn();
    renderAt("/signin", goTo);
    await waitFor(() => expect(screen.getByRole("button", { name: "로그인" })).toBeEnabled());
    await waitFor(() => expect(fetchMock).toHaveBeenCalledWith("sessions", expect.anything()));
    expect(goTo).not.toHaveBeenCalled();
  });

  it("실패·잠김 문구", async () => {
    csrfOk();
    renderAt("/signin?error");
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "아이디 또는 비밀번호가 맞지 않습니다",
    );
  });

  it("잠기면 잠김 문구", async () => {
    csrfOk();
    renderAt("/signin?error=locked");
    expect(await screen.findByRole("alert")).toHaveTextContent("잠시 잠겼습니다");
  });

  it("CSRF 토큰을 못 받으면 보내지 않고 다시 시도할 수 있다", async () => {
    fetchMock.mockResolvedValueOnce(new Response("", { status: 503 }));
    renderAt("/signin");
    expect(await screen.findByText("로그인 서버에 연결하지 못했습니다.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "로그인" })).toBeDisabled();

    csrfOk();
    screen.getByRole("button", { name: "다시 시도" }).click();
    await waitFor(() => expect(screen.getByRole("button", { name: "로그인" })).toBeEnabled());
  });

  it("세션 저장소가 잠시 멈춘 503 이면 잠시 후 다시 하라고 안내한다 (ADR 0036)", async () => {
    fetchMock.mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          type: "urn:commerce-saga:problem:session-store-unavailable",
          status: 503,
        }),
        {
          status: 503,
          headers: { "Content-Type": "application/problem+json", "Retry-After": "5" },
        },
      ),
    );
    renderAt("/signin");
    expect(await screen.findByText(/잠시 후 다시 시도해 주세요/)).toBeInTheDocument();
    expect(screen.queryByText("로그인 서버에 연결하지 못했습니다.")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "로그인" })).toBeDisabled();
  });
});

describe("회원가입 화면", () => {
  it("상대 경로 signup 으로 폼 POST, 중복 아이디 문구", async () => {
    csrfOk();
    const { container } = renderAt("/register?error=duplicate");
    expect(await screen.findByRole("alert")).toHaveTextContent("이미 사용 중인 아이디입니다");
    expect(container.querySelector("form")!.getAttribute("action")).toBe("signup");
    expect(screen.getByLabelText("아이디")).toHaveAttribute("name", "loginId");
    expect(screen.getByRole("link", { name: "로그인" })).toHaveAttribute("href", "/signin");
    // 이메일 인증을 끈 환경이면 칸이 없다
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "가입하고 로그인" })).toBeEnabled(),
    );
    expect(screen.queryByLabelText("이메일")).not.toBeInTheDocument();
  });

  it("이메일로 코드를 받고, 다시 보내기까지 기다리게 한다 (ADR 0044)", async () => {
    csrfOk({ emailVerification: true });
    renderAt("/register");
    fireEvent.change(await screen.findByLabelText("이메일"), {
      target: { value: "me@example.com" },
    });
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 202 }));
    fireEvent.click(screen.getByRole("button", { name: "코드 받기" }));

    expect(await screen.findByRole("status")).toHaveTextContent("코드를 보냈습니다");
    expect(fetchMock).toHaveBeenLastCalledWith(
      "account/email-codes",
      expect.objectContaining({
        method: "POST",
        headers: expect.objectContaining({ "X-CSRF-TOKEN": "t-1" }) as unknown,
        body: JSON.stringify({ email: "me@example.com" }),
      }),
    );
    expect(screen.getByRole("button", { name: "다시 보내기 (60초)" })).toBeDisabled();
    expect(screen.getByLabelText("인증 코드")).toHaveAttribute("name", "emailCode");

    // 주소를 고치면 기다리지 않고 새 주소로 받는다
    fireEvent.change(screen.getByLabelText("이메일"), { target: { value: "me2@example.com" } });
    expect(screen.getByRole("button", { name: "코드 받기" })).toBeEnabled();
  });

  it("이메일 형식이 아니면 보내지 않는다", async () => {
    csrfOk({ emailVerification: true });
    renderAt("/register");
    fireEvent.change(await screen.findByLabelText("이메일"), { target: { value: "me" } });
    fireEvent.click(screen.getByRole("button", { name: "코드 받기" }));
    expect(fetchMock).not.toHaveBeenCalledWith("account/email-codes", expect.anything());
  });

  it("메일을 못 보냈으면 바로 다시 보낼 수 있고, 너무 잦으면 기다린다", async () => {
    csrfOk({ emailVerification: true });
    renderAt("/register");
    fireEvent.change(await screen.findByLabelText("이메일"), {
      target: { value: "me@example.com" },
    });
    fetchMock.mockResolvedValueOnce(new Response("{}", { status: 503 }));
    fireEvent.click(screen.getByRole("button", { name: "코드 받기" }));
    expect(await screen.findByText(/메일을 보내지 못했습니다/)).toBeInTheDocument();

    fetchMock.mockResolvedValueOnce(
      new Response("{}", { status: 429, headers: { "Retry-After": "1800" } }),
    );
    fireEvent.click(screen.getByRole("button", { name: "다시 보내기" }));
    expect(await screen.findByText(/30분 뒤에/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /다시 보내기 \(\d+초\)/ })).toBeDisabled();
  });

  it("코드가 틀려 돌아오면 아이디·이메일을 되살리고, 오류 없이 열면 지운다", async () => {
    csrfOk({ emailVerification: true });
    sessionStorage.setItem(
      "register-draft",
      JSON.stringify({ loginId: "alice", email: "me@example.com" }),
    );
    const first = renderAt("/register?error=code");
    expect(await screen.findByLabelText("이메일")).toHaveValue("me@example.com");
    expect(screen.getByLabelText("아이디")).toHaveValue("alice");
    expect(screen.getByRole("alert")).toHaveTextContent("인증 코드가 맞지 않거나 만료");
    first.unmount();

    renderAt("/register");
    expect(await screen.findByLabelText("이메일")).toHaveValue("");
    expect(sessionStorage.getItem("register-draft")).toBeNull();
  });
});

describe("routerBasename", () => {
  it("<base href> 경로에서 끝 / 를 뗀다", () => {
    expect(routerBasename("http://localhost/")).toBe("/");
    expect(routerBasename("http://example.com/auth/")).toBe("/auth");
  });
});
