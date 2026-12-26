import { expect, it } from "vitest";

import { formatTime } from "./format";

it("시각은 한국 시간으로 분까지, 자정은 00시로 쓴다", () => {
  expect(formatTime("2026-12-25T09:56:01Z")).toBe("2026. 12. 25. 18:56");
  expect(formatTime("2026-12-24T15:00:00Z")).toBe("2026. 12. 25. 00:00");
});
