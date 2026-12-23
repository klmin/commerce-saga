import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { Account } from "@/lib/account";
import { AccountPage } from "./account-page";

const goTo = vi.fn();
const fetchMock = vi.fn();
let account: Account;
let answers: Record<string, () => Response>;
let emailVerification: boolean;
let socialProviders: string[];

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status });
}
const done = () => new Response(null, { status: 204 });

beforeEach(() => {
  goTo.mockReset();
  account = { nickname: "느긋한 고래 4821", loginId: "alice", email: null, identities: [] };
  answers = {};
  emailVerification = true;
  socialProviders = ["google", "kakao"];
  fetchMock.mockReset().mockImplementation(async (url: string, init?: RequestInit) => {
    const key = `${init?.method ?? "GET"} ${url}`;
    if (answers[key]) return answers[key]();
    if (key === "GET account/profile") return json(account);
    if (key === "GET csrf")
      return json({
        parameterName: "_csrf",
        headerName: "X-CSRF-TOKEN",
        token: "t-1",
        emailVerification,
        socialProviders,
      });
    return new Response(null, { status: 500 });
  });
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => vi.unstubAllGlobals());

function open(query = "") {
  render(
    <MemoryRouter initialEntries={[`/my-account${query}`]}>
      <AccountPage goTo={goTo} />
    </MemoryRouter>,
  );
}
const sent = (key: string) =>
  fetchMock.mock.calls.find(([url, init]) => `${init?.method ?? "GET"} ${url}` === key)?.[1];

describe("내 계정 화면", () => {
  it("닉네임을 바꾸면 서버가 다듬은 값으로 다시 채운다", async () => {
    answers["PUT account/nickname"] = () => {
      account = { ...account, nickname: "푸른 고래" };
      return json({ nickname: "푸른 고래" });
    };
    open();
    fireEvent.change(await screen.findByLabelText("화면에 보일 이름"), {
      target: { value: "푸른  고래" },
    });
    fireEvent.click(screen.getByRole("button", { name: "저장" }));

    expect(await screen.findByRole("status")).toHaveTextContent("닉네임을 바꿨습니다");
    await waitFor(() => expect(screen.getByLabelText("화면에 보일 이름")).toHaveValue("푸른 고래"));
    const request = sent("PUT account/nickname");
    expect(request.headers["X-CSRF-TOKEN"]).toBe("t-1");
    expect(JSON.parse(request.body)).toEqual({ nickname: "푸른  고래" });
  });

  it("쓸 수 없는 닉네임이면 넣은 값을 두고 이유를 보인다", async () => {
    answers["PUT account/nickname"] = () => json({}, 400);
    open();
    fireEvent.change(await screen.findByLabelText("화면에 보일 이름"), {
      target: { value: "관리자" },
    });
    fireEvent.click(screen.getByRole("button", { name: "저장" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("사용할 수 없는 닉네임");
    expect(screen.getByLabelText("화면에 보일 이름")).toHaveValue("관리자");
  });

  it("코드로 이메일을 등록하면 등록한 이메일이 보인다", async () => {
    answers["POST account/email/codes"] = () => new Response(null, { status: 202 });
    answers["POST account/email"] = () =>
      json({ type: "urn:commerce-saga:problem:invalid-email-code" }, 400);
    open();
    fireEvent.change(await screen.findByLabelText("이메일"), {
      target: { value: "me@example.com" },
    });
    fireEvent.click(screen.getByRole("button", { name: "코드 받기" }));
    expect(await screen.findByRole("status")).toHaveTextContent("코드를 보냈습니다");
    fireEvent.change(screen.getByLabelText("인증 코드"), { target: { value: "123456" } });
    fireEvent.click(screen.getByRole("button", { name: "이메일 등록" }));
    expect(await screen.findByRole("alert")).toHaveTextContent("인증 코드가 맞지 않거나");
    expect(screen.getByLabelText("이메일")).toHaveValue("me@example.com");

    answers["POST account/email"] = () => {
      account = { ...account, email: "me@example.com" };
      return done();
    };
    fireEvent.click(screen.getByRole("button", { name: "이메일 등록" }));
    expect(await screen.findByText("me@example.com")).toBeInTheDocument();
    expect(screen.queryByLabelText("인증 코드")).toBeNull();
  });

  it("연결은 서버에 먼저 알린 뒤 회사 로그인으로 간다", async () => {
    answers["POST account/identities/kakao"] = done;
    open();
    fireEvent.click(await screen.findByRole("button", { name: "카카오 연결" }));
    await waitFor(() => expect(goTo).toHaveBeenCalledWith("social/authorization/kakao"));
    expect(sent("POST account/identities/kakao").headers["X-CSRF-TOKEN"]).toBe("t-1");

    // 떠나는 동안은 잠그고, 뒤로 가기로 되살아나면 다시 누를 수 있다
    expect(screen.getByRole("button", { name: "카카오 연결" })).toBeDisabled();
    fireEvent(window, new PageTransitionEvent("pageshow", { persisted: true }));
    await waitFor(() => expect(screen.getByRole("button", { name: "카카오 연결" })).toBeEnabled());
  });

  it("해제하면 다시 연결할 수 있게 바뀐다", async () => {
    account = {
      ...account,
      identities: [{ provider: "google", linkedAt: "2026-12-23T00:00:00Z" }],
    };
    answers["DELETE account/identities/google"] = () => {
      account = { ...account, identities: [] };
      return done();
    };
    open("?linked=google");
    expect(await screen.findByText("Google 로그인을 연결했습니다.")).toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Google 해제" }));
    expect(await screen.findByRole("button", { name: "Google 연결" })).toBeEnabled();
    expect(screen.getByRole("status")).toHaveTextContent("Google 로그인을 해제했습니다.");
  });

  it("하나뿐인 로그인 수단은 해제할 수 없고 끈 회사도 연결돼 있으면 보인다", async () => {
    socialProviders = [];
    account = {
      ...account,
      loginId: null,
      email: "me@example.com",
      identities: [{ provider: "naver", linkedAt: "2026-12-23T00:00:00Z" }],
    };
    open();
    const methods = await screen.findByRole("list", { name: "로그인 수단" });
    expect(within(methods).getAllByRole("listitem")).toHaveLength(1);
    expect(screen.getByRole("button", { name: "네이버 해제" })).toBeDisabled();
  });

  it.each([
    ["in-use", "이미 다른 계정에 연결된"],
    ["already-linked", "같은 회사의"],
    ["social", "연결하지 못했습니다"],
  ])("연결하지 못하고 돌아오면(%s) 이유를 보인다", async (error, message) => {
    open(`?error=${error}`);
    expect(await screen.findByRole("alert")).toHaveTextContent(message);
  });

  it("이메일 인증을 끈 환경이면 이메일 칸이 없다", async () => {
    emailVerification = false;
    open();
    await screen.findByLabelText("화면에 보일 이름");
    expect(screen.queryByLabelText("이메일")).toBeNull();
  });

  it("로그인하지 않았으면 로그인을 거쳐 돌아오는 주소로 간다", async () => {
    answers["GET account/profile"] = () => new Response(null, { status: 401 });
    open();
    await waitFor(() => expect(goTo).toHaveBeenCalledWith("account/login"));
  });

  it("불러오지 못하면 다시 시도할 수 있다", async () => {
    answers["GET account/profile"] = () => json({}, 404);
    open();
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    delete answers["GET account/profile"];
    fireEvent.click(screen.getByRole("button", { name: "다시 시도" }));
    expect(await screen.findByText("alice")).toBeInTheDocument();
  });
});
