import { describe, expect, it } from "vitest";

import { kstDay, lastKstDay, parsePostInput, postPhase } from "./post-input";

function form(values: Record<string, string>): FormData {
  const data = new FormData();
  const base = {
    placement: "EVENT",
    title: " 겨울 이벤트 ",
    description: "설명",
    couponId: "c1",
    linkPath: "/events",
    tone: "GREEN",
    sortOrder: "10",
    firstDay: "2026-12-27",
    lastDay: "2026-12-28",
  };
  for (const [k, v] of Object.entries({ ...base, ...values })) {
    data.set(k, v);
  }
  return data;
}

describe("게시물 입력", () => {
  it("첫날 0시부터 마지막 날까지(한국 시간)이고, 이벤트에는 주소와 배경색을 보내지 않는다", () => {
    expect(parsePostInput(form({}))).toEqual({
      ok: true,
      value: {
        placement: "EVENT",
        title: "겨울 이벤트",
        description: "설명",
        couponId: "c1",
        linkPath: null,
        tone: null,
        sortOrder: 10,
        startsAt: "2026-12-26T15:00:00.000Z",
        endsAt: "2026-12-28T15:00:00.000Z",
      },
    });
    expect(kstDay("2026-12-26T15:00:00Z")).toBe("2026-12-27");
    expect(lastKstDay("2026-12-28T15:00:00Z")).toBe("2026-12-28");
  });

  it("하루짜리도 되고, 고칠 때 바꾸지 않은 날의 시각은 그대로 둔다", () => {
    expect(parsePostInput(form({ lastDay: "2026-12-27" }))).toMatchObject({
      ok: true,
      value: { endsAt: "2026-12-27T15:00:00.000Z" },
    });
    const current = { startsAt: "2026-12-27T05:30:00Z", endsAt: "2026-12-28T06:00:00Z" };
    expect(parsePostInput(form({}), current)).toMatchObject({ ok: true, value: current });
    expect(parsePostInput(form({ lastDay: "2026-12-29" }), current)).toMatchObject({
      ok: true,
      value: { startsAt: current.startsAt, endsAt: "2026-12-29T15:00:00.000Z" },
    });
  });

  it("배너에는 쿠폰을 보내지 않고, 쿠폰 없는 이벤트는 null", () => {
    expect(parsePostInput(form({ placement: "HOME_BANNER" }))).toMatchObject({
      ok: true,
      value: { couponId: null, linkPath: "/events", tone: "GREEN" },
    });
    expect(parsePostInput(form({ couponId: "" }))).toMatchObject({
      ok: true,
      value: { couponId: null },
    });
  });

  it("공지는 본문이 길어도 되고, 팝업은 주소가 없어도 된다. 자리에 맞지 않는 값은 보내지 않는다", () => {
    expect(
      parsePostInput(form({ placement: "NOTICE", description: "가".repeat(1_000) })),
    ).toMatchObject({
      ok: true,
      value: { placement: "NOTICE", couponId: null, linkPath: null, tone: null },
    });
    expect(parsePostInput(form({ placement: "POPUP" }))).toMatchObject({
      ok: true,
      value: { placement: "POPUP", couponId: null, linkPath: "/events", tone: null },
    });
    expect(parsePostInput(form({ placement: "POPUP", linkPath: "" }))).toMatchObject({
      ok: true,
      value: { linkPath: null },
    });
  });

  it.each(["https://example.com", "https://chart.klmin.dev/a?b=c#d"])(
    "배너와 팝업은 다른 사이트 %s 로도 보낸다",
    (linkPath) => {
      for (const placement of ["HOME_BANNER", "POPUP"]) {
        expect(parsePostInput(form({ placement, linkPath }))).toMatchObject({
          ok: true,
          value: { linkPath },
        });
      }
    },
  );

  it.each([
    [{ placement: "NOTICE", description: "가".repeat(1_001) }, /설명/],
    [{ placement: "POPUP", linkPath: "http://example.com" }, /주소/],
    [{ title: " " }, /제목/],
    [{ title: "가".repeat(61) }, /제목/],
    [{ description: "가".repeat(301) }, /설명/],
    [{ placement: "HOME_BANNER", linkPath: "javascript:alert(1)" }, /주소/],
    [{ placement: "HOME_BANNER", linkPath: "https://example.com@evil.com" }, /주소/],
    [{ placement: "HOME_BANNER", linkPath: `https://example.com/${"a".repeat(181)}` }, /주소/],
    [{ placement: "HOME_BANNER", linkPath: "//example.com" }, /주소/],
    [{ placement: "HOME_BANNER", linkPath: "/\\example.com" }, /주소/],
    [{ sortOrder: "1000" }, /순서/],
    [{ sortOrder: "-1" }, /순서/],
    [{ lastDay: "" }, /끝/],
    [{ lastDay: "2026-12-26" }, /끝/],
  ])("잘못된 값 %o 은 오류", (values, message) => {
    const parsed = parsePostInput(form(values));
    expect(parsed.ok ? "" : parsed.error).toMatch(message);
  });
});

it("게시물 상태: 꺼짐 / 예정 / 보이는 중 / 끝남", () => {
  const post = {
    enabled: true,
    startsAt: "2026-12-27T00:00:00Z",
    endsAt: "2026-12-28T00:00:00Z",
  };
  expect(postPhase(post, new Date("2026-12-26T23:59:59Z"))).toBe("scheduled");
  expect(postPhase(post, new Date(post.startsAt))).toBe("showing");
  expect(postPhase({ ...post, enabled: false }, new Date(post.startsAt))).toBe("off");
  expect(postPhase(post, new Date(post.endsAt))).toBe("ended");
});
