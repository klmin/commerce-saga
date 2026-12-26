import { ApiError } from "@commerce/bff/api";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { render, screen } from "@testing-library/react";
import { expect, it } from "vitest";

it("화면 제목을 탭 제목으로 쓰고 떠나면 되돌린다. 카드 제목은 제목 태그다", () => {
  const site = document.title;
  const { unmount } = render(
    <Page title="장바구니">
      <Section title="담은 상품">내용</Section>
    </Page>,
  );
  expect(document.title).toMatch(/^장바구니 ·/);
  expect(screen.getByRole("heading", { level: 2, name: "담은 상품" })).toBeInTheDocument();
  unmount();
  expect(document.title).toBe(site);
});

it("서버가 준 문구만 보이고, 연결 실패 같은 영어 오류는 우리말로 바꾼다", () => {
  const { rerender } = render(<LoadError error={new ApiError(409, "가격이 바뀌었습니다")} />);
  expect(screen.getByRole("alert")).toHaveTextContent("가격이 바뀌었습니다");
  rerender(<LoadError error={new TypeError("Failed to fetch")} />);
  expect(screen.getByRole("alert")).toHaveTextContent(
    "불러오지 못했습니다. 잠시 뒤 다시 시도해 주세요.",
  );
});
