import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { routerBasename } from "@/lib/base";
import { PrivacyPolicy, TermsOfService } from "./legal-documents";
import { PasswordResetPage } from "./password-reset-page";
import { RegisterPage } from "./register-page";
import { SignInPage } from "./signin-page";

function renderAt(path: string, goTo: (url: string) => void = vi.fn()) {
  const router = createMemoryRouter(
    [
      { path: "/signin", element: <SignInPage goTo={goTo} /> },
      { path: "/register", element: <RegisterPage goTo={goTo} /> },
      { path: "/password-reset", element: <PasswordResetPage /> },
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
  it("쇼핑몰이 아니라 klmin.dev 계정으로 보인다", () => {
    csrfOk();
    const { container } = renderAt("/signin");
    expect(container).toHaveTextContent("klmin.dev 의 모든 서비스를.");
    expect(container).not.toHaveTextContent(/Orderly|쇼핑/);
  });

  it.each([
    ["처리방침", PrivacyPolicy],
    ["약관", TermsOfService],
  ])("계정의 %s에는 특정 서비스의 내용이 없다", (_, Document) => {
    const { container } = render(<Document />);
    expect(container).toHaveTextContent("klmin.dev 계정");
    expect(container).not.toHaveTextContent(/Orderly|쇼핑|주문|리뷰/);
  });

  it.each(["/signin", "/register"])("%s 아래에 처리방침·약관 링크가 있다", (path) => {
    csrfOk();
    renderAt(path);
    expect(screen.getByRole("link", { name: "개인정보 처리방침" })).toHaveAttribute(
      "href",
      "/privacy",
    );
    expect(screen.getByRole("link", { name: "이용약관" })).toHaveAttribute("href", "/terms");
  });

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
  /** 입력을 모두 채우고 가입을 누른다. 응답은 signup 에만 준다 */
  async function fillAndSubmit(response: Response) {
    const password = await screen.findByLabelText("비밀번호");
    fireEvent.change(screen.getByLabelText("아이디"), { target: { value: "alice" } });
    fireEvent.change(password, { target: { value: "password1" } });
    fireEvent.change(await screen.findByLabelText("이메일"), {
      target: { value: "me@example.com" },
    });
    fireEvent.change(screen.getByLabelText("인증 코드"), { target: { value: "123456" } });
    fetchMock.mockResolvedValueOnce(response);
    fireEvent.click(screen.getByRole("button", { name: "가입하고 로그인" }));
  }

  function rejected(type: string, status: number) {
    return new Response(JSON.stringify({ type: `urn:commerce-saga:problem:${type}` }), {
      status,
      headers: { "Content-Type": "application/problem+json" },
    });
  }

  it("상대 경로 signup 으로 보내고, 성공하면 이어서 갈 주소로 간다", async () => {
    csrfOk({ emailVerification: true });
    const goTo = vi.fn();
    renderAt("/register", goTo);
    await fillAndSubmit(Response.json({ redirectTo: "/oauth2/authorize?x=1" }));
    await waitFor(() => expect(goTo).toHaveBeenCalledWith("/oauth2/authorize?x=1"));
    expect(fetchMock).toHaveBeenLastCalledWith(
      "signup",
      expect.objectContaining({
        method: "POST",
        headers: expect.objectContaining({ "X-CSRF-TOKEN": "t-1" }) as unknown,
        body: JSON.stringify({
          loginId: "alice",
          password: "password1",
          email: "me@example.com",
          emailCode: "123456",
        }),
      }),
    );
    // 화면을 떠나는 동안 다시 누르지 못한다
    expect(screen.getByRole("button", { name: "가입하는 중" })).toBeDisabled();
  });

  it.each([
    ["duplicate-login-id", 409, "아이디", /이미 사용 중인 아이디/],
    ["duplicate-email", 409, "이메일", /이미 가입된 이메일/],
    ["invalid-email-code", 400, "인증 코드", /맞지 않거나 만료/],
  ])(
    "거절되면(%s) 그 칸에 이유를 보이고 입력은 모두 남는다",
    async (type, status, label, message) => {
      csrfOk({ emailVerification: true });
      const goTo = vi.fn();
      renderAt("/register", goTo);
      await fillAndSubmit(rejected(type, status));
      await waitFor(() =>
        expect(screen.getByLabelText(label)).toHaveAccessibleDescription(message),
      );
      expect(screen.getByLabelText("아이디")).toHaveValue("alice");
      expect(screen.getByLabelText("비밀번호")).toHaveValue("password1");
      expect(screen.getByLabelText("이메일")).toHaveValue("me@example.com");
      expect(screen.getByLabelText("인증 코드")).toHaveValue("123456");
      expect(screen.getByRole("button", { name: "가입하고 로그인" })).toBeEnabled();
      expect(goTo).not.toHaveBeenCalled();
    },
  );

  it("옛 서버가 가입 화면(HTML)으로 돌려보내면 이동하지 않고 다시 하라고 안내한다", async () => {
    csrfOk({ emailVerification: true });
    const goTo = vi.fn();
    renderAt("/register", goTo);
    await fillAndSubmit(new Response("<!doctype html>", { status: 200 }));
    expect(await screen.findByRole("alert")).toHaveTextContent("가입하지 못했습니다");
    expect(goTo).not.toHaveBeenCalled();
  });

  it("아이디 형식을 입력하는 동안 알리고, 짧은 것은 칸을 떠날 때 알린다", async () => {
    csrfOk();
    renderAt("/register");
    const loginId = await screen.findByLabelText("아이디");
    fireEvent.change(loginId, { target: { value: "Al" } });
    expect(loginId).toHaveAccessibleDescription(/만 쓸 수 있습니다/);
    fireEvent.change(loginId, { target: { value: "al" } });
    expect(loginId).toHaveAccessibleDescription(/4~30자/);
    fireEvent.blur(loginId);
    expect(loginId).toHaveAccessibleDescription("4자 이상 입력해 주세요.");
    fireEvent.change(loginId, { target: { value: "a".repeat(31) } });
    expect(loginId).toHaveAccessibleDescription("30자까지 쓸 수 있습니다.");
    fireEvent.change(loginId, { target: { value: "alice_1" } });
    expect(loginId).not.toHaveAttribute("aria-invalid");
  });

  it("이메일 인증을 끈 환경이면 이메일 칸이 없다", async () => {
    csrfOk();
    renderAt("/register");
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "가입하고 로그인" })).toBeEnabled(),
    );
    expect(screen.queryByLabelText("이메일")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "로그인" })).toHaveAttribute("href", "/signin");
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

  it("코드를 새로 받으면 앞 코드의 오류를 지운다", async () => {
    csrfOk({ emailVerification: true });
    renderAt("/register");
    await fillAndSubmit(rejected("invalid-email-code", 400));
    expect(await screen.findByRole("alert")).toHaveTextContent("인증 코드가 맞지 않거나 만료");
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 202 }));
    fireEvent.click(screen.getByRole("button", { name: "코드 받기" }));
    expect(await screen.findByRole("status")).toHaveTextContent("코드를 보냈습니다");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
});

describe("입력칸 안내", () => {
  it("규칙을 칸 아래에 보이고, 오류가 있으면 그 칸에 오류를 보인다", async () => {
    csrfOk();
    const first = renderAt("/register");
    expect(await screen.findByLabelText("아이디")).toHaveAccessibleDescription(/4~30자/);
    expect(screen.getByLabelText("비밀번호")).toHaveAccessibleDescription("8~64자");
    first.unmount();

    renderAt("/register?error=duplicate");
    const loginId = await screen.findByLabelText("아이디");
    expect(loginId).toHaveAccessibleDescription("이미 사용 중인 아이디입니다.");
    expect(loginId).toHaveAttribute("aria-invalid", "true");
    expect(screen.getByLabelText("비밀번호")).not.toHaveAttribute("aria-invalid");
  });

  it("비밀번호를 보고 다시 숨긴다", async () => {
    csrfOk();
    renderAt("/signin");
    const password = await screen.findByLabelText("비밀번호");
    expect(password).toHaveAttribute("type", "password");
    fireEvent.click(screen.getByRole("button", { name: "비밀번호 보기" }));
    expect(password).toHaveAttribute("type", "text");
    fireEvent.click(screen.getByRole("button", { name: "비밀번호 숨기기" }));
    expect(password).toHaveAttribute("type", "password");
  });
});

describe("비밀번호 재설정 화면", () => {
  async function fill() {
    fireEvent.change(await screen.findByLabelText("이메일"), {
      target: { value: "me@example.com" },
    });
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 202 }));
    fireEvent.click(screen.getByRole("button", { name: "코드 받기" }));
    await screen.findByRole("status");
    fireEvent.change(screen.getByLabelText("인증 코드"), { target: { value: "123456" } });
    fireEvent.change(screen.getByLabelText("새 비밀번호"), { target: { value: "new-password" } });
  }

  function submit() {
    fireEvent.click(screen.getByRole("button", { name: "비밀번호 바꾸기" }));
  }

  it("코드를 받아 바꾸면 로그인 화면으로 가서 알린다", async () => {
    csrfOk({ emailVerification: true });
    renderAt("/signin");
    fireEvent.click(await screen.findByRole("link", { name: "비밀번호 찾기" }));
    await fill();
    expect(fetchMock).toHaveBeenLastCalledWith(
      "account/password-resets/codes",
      expect.objectContaining({ body: JSON.stringify({ email: "me@example.com" }) }),
    );

    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }));
    submit();
    expect(await screen.findByText(/새 비밀번호로 로그인해 주세요/)).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith(
      "account/password-resets",
      expect.objectContaining({
        method: "POST",
        headers: expect.objectContaining({ "X-CSRF-TOKEN": "t-1" }) as unknown,
        body: JSON.stringify({
          email: "me@example.com",
          emailCode: "123456",
          newPassword: "new-password",
        }),
      }),
    );
  });

  it("틀린 코드는 코드 칸 아래에 알리고 입력을 남긴다", async () => {
    csrfOk({ emailVerification: true });
    renderAt("/password-reset");
    await fill();
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ type: "urn:commerce-saga:problem:invalid-email-code" }), {
        status: 400,
      }),
    );
    submit();
    expect(await screen.findByRole("alert")).toHaveTextContent("인증 코드가 맞지 않거나 만료");
    expect(screen.getByLabelText("인증 코드")).toHaveAccessibleDescription(/맞지 않거나 만료/);
    expect(screen.getByLabelText("새 비밀번호")).toHaveValue("new-password");
  });

  it("서버 오류는 폼 위에 알리고 다시 보낼 수 있다", async () => {
    csrfOk({ emailVerification: true });
    renderAt("/password-reset");
    await fill();
    fetchMock.mockResolvedValueOnce(new Response("{}", { status: 500 }));
    submit();
    expect(await screen.findByRole("alert")).toHaveTextContent("끝내지 못했습니다");
    expect(screen.getByRole("button", { name: "비밀번호 바꾸기" })).toBeEnabled();
  });

  it("메일을 보낼 수 없는 환경이면 링크가 없고, 바로 와도 안내만 보인다", async () => {
    csrfOk();
    const first = renderAt("/signin");
    await waitFor(() => expect(screen.getByRole("button", { name: "로그인" })).toBeEnabled());
    expect(screen.queryByRole("link", { name: "비밀번호 찾기" })).not.toBeInTheDocument();
    first.unmount();

    renderAt("/password-reset");
    expect(await screen.findByText(/비밀번호를 재설정할 수 없습니다/)).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "비밀번호 바꾸기" })).not.toBeInTheDocument();
  });
});

describe("routerBasename", () => {
  it("<base href> 경로에서 끝 / 를 뗀다", () => {
    expect(routerBasename("http://localhost/")).toBe("/");
    expect(routerBasename("http://example.com/auth/")).toBe("/auth");
  });
});
