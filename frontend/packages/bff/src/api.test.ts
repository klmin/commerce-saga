import { afterEach, describe, expect, it, vi } from "vitest";

import {
  api,
  ApiError,
  isSessionStoreUnavailable,
  browser,
  LoginFailedError,
  SESSION_STORE_UNAVAILABLE,
  loginUrl,
  startLogin,
  withoutLoginError,
  xsrfToken,
} from "./api";
import { createQueryClient, SESSION_STORE_RETRY_MS } from "./session";

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("xsrfToken", () => {
  it("쿠키 XSRF-TOKEN 값을 읽는다", () => {
    expect(xsrfToken("a=1; XSRF-TOKEN=abc%3D; b=2")).toBe("abc=");
    expect(xsrfToken("a=1")).toBeUndefined();
  });
});

describe("loginUrl", () => {
  it("클라이언트 이름 없이 auto 로, 돌아올 곳은 앞 경로까지 포함한 전체 경로", () => {
    expect(loginUrl("/admin/orders?x=1")).toBe(
      "/oauth2/authorization/auto?return_to=%2Fadmin%2Forders%3Fx%3D1",
    );
  });
});

describe("api", () => {
  it("상태를 바꾸는 요청에 X-XSRF-TOKEN 을 붙이고 같은 출처 쿠키로 보낸다", async () => {
    document.cookie = "XSRF-TOKEN=tok";
    const fetchMock = vi.fn().mockResolvedValue(new Response('{"ok":true}', { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);

    await expect(
      api("/api/cart/items/01900000-0000-7000-8000-000000000001", { method: "PUT", body: "{}" }),
    ).resolves.toEqual({
      ok: true,
    });
    const [path, init] = fetchMock.mock.calls[0];
    expect(path).toBe("/api/cart/items/01900000-0000-7000-8000-000000000001");
    expect(init.credentials).toBe("same-origin");
    expect(new Headers(init.headers).get("X-XSRF-TOKEN")).toBe("tok");
    expect(new Headers(init.headers).get("Content-Type")).toBe("application/json");
  });

  it("GET 에는 CSRF 헤더를 붙이지 않는다", async () => {
    document.cookie = "XSRF-TOKEN=tok";
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);
    await expect(api("/api/me")).resolves.toBeUndefined();
    expect(new Headers(fetchMock.mock.calls[0][1].headers).has("X-XSRF-TOKEN")).toBe(false);
  });

  it("FormData 본문은 Content-Type 을 정하지 않는다 (브라우저가 multipart boundary 를 붙인다)", async () => {
    document.cookie = "XSRF-TOKEN=tok";
    const fetchMock = vi.fn().mockResolvedValue(new Response("{}", { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);
    const body = new FormData();
    body.set("file", new Blob(["x"], { type: "image/png" }), "a.png");
    await api("/api/admin/products/01900000-0000-7000-8000-000000000001/image", {
      method: "POST",
      body,
    });
    const headers = new Headers(fetchMock.mock.calls[0][1].headers);
    expect(headers.has("Content-Type")).toBe(false);
    expect(headers.get("X-XSRF-TOKEN")).toBe("tok");
    expect(fetchMock.mock.calls[0][1].body).toBe(body);
  });

  it("오류는 Problem Details 로 읽는다", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ title: "Conflict", detail: "가격이 바뀌었습니다" }), {
          status: 409,
        }),
      ),
    );
    const error = await api("/api/orders", { method: "POST", body: "{}" }).catch((e) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 409, message: "가격이 바뀌었습니다" });
  });

  it("영어 상태 이름(title)만 있으면 기본 문구를 쓴다", async () => {
    vi.stubGlobal(
      "fetch",
      vi
        .fn()
        .mockResolvedValue(
          new Response(JSON.stringify({ title: "Internal Server Error" }), { status: 500 }),
        ),
    );
    await expect(api("/api/orders")).rejects.toThrow("요청을 처리하지 못했습니다.");
  });

  it("401 이면 지금 화면으로 돌아오게 로그인을 시작한다", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("", { status: 401 })));
    vi.spyOn(browser, "currentPath").mockReturnValue("/orders?before=x");
    const assign = vi.spyOn(browser, "assign").mockImplementation(() => {});
    void api("/api/orders");
    await vi.waitFor(() =>
      expect(assign).toHaveBeenCalledWith(
        "/oauth2/authorization/auto?return_to=%2Forders%3Fbefore%3Dx",
      ),
    );
  });
});

it("로그인으로 떠난 화면이 뒤로 가기로 되살아나면 새로 읽는다", () => {
  vi.spyOn(browser, "currentPath").mockReturnValue("/");
  vi.spyOn(browser, "assign").mockImplementation(() => {});
  const reload = vi.spyOn(browser, "reload").mockImplementation(() => {});
  void startLogin(true);
  const show = (persisted: boolean) =>
    window.dispatchEvent(Object.assign(new Event("pageshow"), { persisted }));
  show(false);
  expect(reload).not.toHaveBeenCalled();
  show(true);
  expect(reload).toHaveBeenCalled();
});

describe("세션 저장소를 잠시 쓸 수 없음 (503, ADR 0036)", () => {
  const unavailable = () =>
    new Response(
      JSON.stringify({
        type: SESSION_STORE_UNAVAILABLE,
        status: 503,
        detail: "로그인 정보를 잠시 확인할 수 없습니다. 잠시 후 다시 시도해 주세요.",
      }),
      { status: 503, headers: { "Content-Type": "application/problem+json", "Retry-After": "5" } },
    );

  it("로그인을 시작하지 않고 잠시 후 다시 하라는 오류", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(unavailable()));
    const assign = vi.spyOn(browser, "assign").mockImplementation(() => {});
    const error = await api("/api/me").catch((e) => e);
    expect(assign).not.toHaveBeenCalled();
    expect(isSessionStoreUnavailable(error)).toBe(true);
    expect(error).toMatchObject({ status: 503, message: expect.stringContaining("잠시 후 다시") });
  });

  it("다른 503 은 세션 저장소 오류로 보지 않는다", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("", { status: 503 })));
    const error = await api("/api/orders").catch((e) => e);
    expect(isSessionStoreUnavailable(error)).toBe(false);
  });

  it("조회는 Retry-After 간격으로 세 번까지 다시 하고, 다른 5xx 는 한 번", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(unavailable()));
    const storeDown = await api("/api/me").catch((e) => e);
    const other = new ApiError(500, "서버 오류");
    const { retry, retryDelay } = createQueryClient().getDefaultOptions().queries!;
    const retries = retry as (count: number, error: unknown) => boolean;
    const delay = retryDelay as (count: number, error: unknown) => number;

    expect([0, 1, 2, 3].map((n) => retries(n, storeDown))).toEqual([true, true, true, false]);
    expect(delay(0, storeDown)).toBe(SESSION_STORE_RETRY_MS);
    expect([0, 1].map((n) => retries(n, other))).toEqual([true, false]);
  });
});

describe("로그인 실패로 돌아온 화면 (?login_error)", () => {
  it("자동으로 다시 로그인하지 않고 LoginFailedError", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("", { status: 401 })));
    vi.spyOn(browser, "currentPath").mockReturnValue("/?login_error");
    const assign = vi.spyOn(browser, "assign").mockImplementation(() => {});
    await expect(api("/api/me")).rejects.toBeInstanceOf(LoginFailedError);
    expect(assign).not.toHaveBeenCalled();
  });

  it("다시 로그인(force)은 login_error 를 뺀 곳으로 돌아오게 시작한다", () => {
    vi.spyOn(browser, "currentPath").mockReturnValue("/orders?login_error&before=x");
    const assign = vi.spyOn(browser, "assign").mockImplementation(() => {});
    void startLogin(true);
    expect(assign).toHaveBeenCalledWith(
      "/oauth2/authorization/auto?return_to=%2Forders%3Fbefore%3Dx",
    );
    expect(withoutLoginError("/?login_error")).toBe("/");
  });
});
