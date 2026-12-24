import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { PendingSocial } from "@/lib/social-signup";
import { RegisterPage } from "./register-page";
import { SignInPage } from "./signin-page";
import { SocialSignUpPage } from "./social-signup-page";

const PENDING: PendingSocial = {
  provider: "google",
  email: "me@example.com",
  verified: false,
  registered: false,
  nickname: "용감한수달0012",
};
const fetchMock = vi.fn();
let routes: Record<string, () => Response>;

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });

function csrf(socialProviders?: string[]) {
  return () =>
    json({
      parameterName: "_csrf",
      headerName: "X-CSRF-TOKEN",
      token: "t-1",
      emailVerification: true,
      socialProviders,
    });
}

beforeEach(() => {
  routes = {
    "GET csrf": csrf(["google"]),
    "GET sessions": () => new Response("", { status: 401 }),
    "GET social/signup": () => json(PENDING),
  };
  fetchMock.mockReset();
  fetchMock.mockImplementation((url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    const route = routes[key];
    return route
      ? Promise.resolve(route())
      : Promise.reject(new Error(`예상하지 않은 요청 ${key}`));
  });
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

function renderAt(path: string, goTo: (url: string) => void = vi.fn()) {
  const router = createMemoryRouter(
    [
      { path: "/signin", element: <SignInPage /> },
      { path: "/register", element: <RegisterPage /> },
      { path: "/social-signup", element: <SocialSignUpPage goTo={goTo} /> },
    ],
    { initialEntries: [path] },
  );
  return render(<RouterProvider router={router} />);
}

async function press(name: string) {
  const button = await screen.findByRole("button", { name });
  await waitFor(() => expect(button).toBeEnabled());
  fireEvent.click(button);
}

function posted(url: string): unknown {
  const call = fetchMock.mock.calls.find(
    ([u, init]) => u === url && (init as RequestInit | undefined)?.method === "POST",
  );
  const init = call?.[1] as RequestInit;
  expect(init.headers).toMatchObject({ "X-CSRF-TOKEN": "t-1" });
  return JSON.parse(init.body as string);
}

describe("소셜 로그인 버튼", () => {
  it.each(["/signin", "/register"])("%s: 켜진 회사만 상대 경로 링크로 보인다", async (path) => {
    routes["GET csrf"] = csrf(["google", "kakao", "naver", "unknown"]);
    renderAt(path);
    expect(await screen.findByRole("link", { name: "Google로 계속하기" })).toHaveAttribute(
      "href",
      "social/authorization/google",
    );
    expect(screen.getByRole("link", { name: "카카오로 계속하기" })).toHaveAttribute(
      "href",
      "social/authorization/kakao",
    );
    expect(screen.getByRole("link", { name: "네이버로 계속하기" })).toHaveAttribute(
      "href",
      "social/authorization/naver",
    );
    expect(screen.getAllByRole("link", { name: /계속하기/ })).toHaveLength(3);
  });

  it("켜진 회사가 없거나 서버가 모르는 값이면 보이지 않는다", async () => {
    routes["GET csrf"] = csrf();
    renderAt("/signin");
    await waitFor(() => expect(screen.getByRole("button", { name: "로그인" })).toBeEnabled());
    expect(screen.queryByRole("link", { name: /계속하기/ })).not.toBeInTheDocument();
  });

  it("취소·실패하고 돌아오면 알린다", async () => {
    renderAt("/signin?error=social");
    expect(await screen.findByRole("alert")).toHaveTextContent("소셜 로그인을 끝내지 못했습니다");
  });
});

describe("소셜 가입 마무리", () => {
  it("이메일을 인증하고 닉네임을 정하면 가입하고 로그인을 이어 간다", async () => {
    routes["POST social/signup/codes"] = () => new Response("", { status: 202 });
    routes["POST social/signup/email"] = () => json({ ...PENDING, verified: true });
    routes["POST social/signup"] = () => json({ redirectTo: "/oauth2/authorize?x=1" });
    const goTo = vi.fn();
    renderAt("/social-signup", goTo);

    expect(await screen.findByLabelText("이메일")).toHaveValue("me@example.com");
    await press("코드 받기");
    await waitFor(() => expect(posted("social/signup/codes")).toEqual({ email: "me@example.com" }));
    fireEvent.change(await screen.findByLabelText("인증 코드"), { target: { value: "123456" } });
    await press("이메일 확인");

    const nickname = await screen.findByLabelText("닉네임");
    expect(posted("social/signup/email")).toEqual({
      email: "me@example.com",
      emailCode: "123456",
    });
    expect(nickname).toHaveValue("용감한수달0012");
    fireEvent.change(nickname, { target: { value: "수달" } });
    await press("가입하고 로그인");
    await waitFor(() => expect(goTo).toHaveBeenCalledWith("/oauth2/authorize?x=1"));
    expect(posted("social/signup")).toEqual({ nickname: "수달" });
  });

  it("회사가 준 이메일은 고정하고, 다른 이메일을 쓴다고 해야 고칠 수 있다", async () => {
    routes["POST social/signup/codes"] = () => new Response("", { status: 202 });
    renderAt("/social-signup");
    const email = await screen.findByLabelText("이메일");
    expect(email).toHaveAttribute("readonly");
    await press("코드 받기");
    expect(await screen.findByRole("status")).toHaveTextContent("코드를 보냈습니다");

    await press("다른 이메일 사용");
    expect(email).not.toHaveAttribute("readonly");
    expect(email).toHaveValue("");
    expect(email).toHaveFocus();
    // 앞 이메일로 보낸 코드의 안내와 기다리는 시간은 새 이메일에 맞지 않는다
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "코드 받기" })).toBeEnabled();
    expect(screen.queryByRole("button", { name: "다른 이메일 사용" })).not.toBeInTheDocument();
  });

  it("회사가 이메일을 주지 않으면 처음부터 입력한다", async () => {
    routes["GET social/signup"] = () => json({ ...PENDING, provider: "kakao", email: null });
    renderAt("/social-signup");
    expect(await screen.findByLabelText("이메일")).not.toHaveAttribute("readonly");
    expect(screen.queryByRole("button", { name: "다른 이메일 사용" })).not.toBeInTheDocument();
  });

  it("틀린 코드는 코드 칸 아래에 알린다", async () => {
    routes["POST social/signup/email"] = () =>
      json({ type: "urn:commerce-saga:problem:invalid-email-code" }, 400);
    renderAt("/social-signup");
    fireEvent.change(await screen.findByLabelText("인증 코드"), { target: { value: "000000" } });
    await press("이메일 확인");
    await waitFor(() =>
      expect(screen.getByLabelText("인증 코드")).toHaveAccessibleDescription(/맞지 않거나 만료/),
    );
  });

  it("이미 가입한 이메일이면 연결하거나 다른 이메일을 쓸 수 있다", async () => {
    routes["GET social/signup"] = () => json({ ...PENDING, verified: true, registered: true });
    routes["POST social/signup/link"] = () => json({ redirectTo: "/shop" });
    const goTo = vi.fn();
    const first = renderAt("/social-signup", goTo);
    expect(await screen.findByText("me@example.com")).toBeInTheDocument();
    await press("연결하고 로그인");
    await waitFor(() => expect(goTo).toHaveBeenCalledWith("/shop"));
    first.unmount();

    renderAt("/social-signup");
    await press("다른 이메일로 가입");
    expect(await screen.findByLabelText("이메일")).toHaveValue("");
  });

  it("쓸 수 없는 닉네임은 그 칸 아래에 알린다", async () => {
    routes["GET social/signup"] = () => json({ ...PENDING, verified: true });
    routes["POST social/signup"] = () => json({}, 400);
    renderAt("/social-signup");
    await press("가입하고 로그인");
    await waitFor(() =>
      expect(screen.getByLabelText("닉네임")).toHaveAccessibleDescription(/사용할 수 없는/),
    );
  });

  it("그사이 이메일이 가입되면 상태를 다시 읽어 연결 화면으로 바뀐다", async () => {
    routes["GET social/signup"] = () => json({ ...PENDING, verified: true });
    routes["POST social/signup"] = () => json({}, 409);
    renderAt("/social-signup");
    await screen.findByLabelText("닉네임");
    routes["GET social/signup"] = () => json({ ...PENDING, verified: true, registered: true });
    await press("가입하고 로그인");
    expect(await screen.findByRole("button", { name: "연결하고 로그인" })).toBeInTheDocument();
    expect(screen.getByRole("alert")).toHaveTextContent("상태가 바뀌었습니다");
  });

  it("시간이 지났으면 다시 로그인하라고 안내한다", async () => {
    routes["GET social/signup"] = () => json({}, 404);
    renderAt("/social-signup");
    expect(await screen.findByRole("alert")).toHaveTextContent("소셜 로그인을 다시 해 주세요");
    expect(screen.queryByRole("button", { name: /가입|연결|확인/ })).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "로그인으로 돌아가기" })).toBeInTheDocument();
  });
});
