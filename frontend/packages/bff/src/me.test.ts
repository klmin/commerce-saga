import { describe, expect, it } from "vitest";

import { displayName } from "./me";

const userId = "01900000-0000-7000-8001-0000f54d32a7";

describe("displayName", () => {
  it("닉네임을 보이고, 모르는 옛 세션이면 로그인 아이디나 id 끝 8자", () => {
    expect(displayName({ userId, loginId: "klmin", nickname: "느긋한 고래 4821" })).toBe(
      "느긋한 고래 4821님",
    );
    expect(displayName({ userId, loginId: "klmin" })).toBe("klmin님");
    expect(displayName({ userId, loginId: null })).toBe("사용자 #f54d32a7");
  });
});
