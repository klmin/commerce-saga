import { render } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { expect, it } from "vitest";

import { NotFoundPage } from "./not-found-page";

it("없는 주소는 탭 제목에도 찾을 수 없다고 쓴다", () => {
  render(<NotFoundPage />, { wrapper: MemoryRouter });
  expect(document.title).toMatch(/^페이지를 찾을 수 없습니다 ·/);
});
