import { expect, it } from "vitest";

import { outsideHost } from "./post-link";

it.each([
  ["/events", undefined],
  ["/?next=https://example.com", undefined],
  ["https://chart.klmin.dev", "chart.klmin.dev"],
  ["https://example.com/a?b=c", "example.com"],
  ["https://example.com?b=/c", "example.com"],
])("%s 의 다른 사이트 도메인은 %s", (link, host) => {
  expect(outsideHost(link)).toBe(host);
});
