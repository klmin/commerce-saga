import { describe, expect, it } from "vitest";

import { tossIntegration } from "./toss-keys";

describe("토스 키 종류 (ADR 0043)", () => {
  it("결제위젯 연동 키면 결제위젯", () => {
    expect(tossIntegration("test_gck_docs_abc")).toBe("widget");
  });

  it("API 개별 연동 키면 결제창", () => {
    expect(tossIntegration("test_ck_abc")).toBe("window");
  });
});
