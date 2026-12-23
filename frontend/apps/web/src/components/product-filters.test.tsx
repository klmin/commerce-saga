import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider, useSearchParams } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";

import { AppliedFilters, ProductFilters, SortSelect } from "@/components/product-filters";
import { parseSearch } from "@/lib/search";

function Harness() {
  const [params] = useSearchParams();
  const criteria = parseSearch(Object.fromEntries(params));
  return (
    <>
      <ProductFilters criteria={criteria} />
      <SortSelect criteria={criteria} />
      <AppliedFilters criteria={criteria} />
    </>
  );
}

function open(url: string) {
  const router = createMemoryRouter([{ path: "/", element: <Harness /> }], {
    initialEntries: [url],
  });
  render(<RouterProvider router={router} />);
  return () => router.state.location.search;
}

describe("검색 조건", () => {
  afterEach(() => vi.restoreAllMocks());

  it("정렬과 품절 제외는 고르는 즉시 적용하고 검색어·카테고리는 유지한다", async () => {
    const search = open("/?q=a&category=digital");
    fireEvent.change(screen.getByLabelText("정렬"), { target: { value: "price-asc" } });
    await waitFor(() => expect(search()).toBe("?q=a&category=digital&sort=price-asc"));
    fireEvent.click(screen.getByLabelText("품절 제외"));
    await waitFor(() =>
      expect(search()).toBe("?q=a&category=digital&sort=price-asc&inStockOnly=true"),
    );
    await waitFor(() => expect(screen.getByLabelText("품절 제외")).toBeChecked());
    fireEvent.click(screen.getByLabelText("품절 제외"));
    await waitFor(() => expect(search()).toBe("?q=a&category=digital&sort=price-asc"));
  });

  it("가격은 쓰는 동안에는 두고 Enter 나 칸을 벗어날 때 적용한다", async () => {
    const search = open("/");
    const min = screen.getByLabelText("최소 가격");
    fireEvent.change(min, { target: { value: "10,000원" } });
    expect(min).toHaveValue("10000");
    expect(search()).toBe("");
    fireEvent.keyDown(min, { key: "Enter" });
    await waitFor(() => expect(search()).toBe("?minPrice=10000"));

    const max = screen.getByLabelText("최대 가격");
    fireEvent.change(max, { target: { value: "50000" } });
    fireEvent.blur(max);
    await waitFor(() => expect(search()).toBe("?minPrice=10000&maxPrice=50000"));
  });

  it("거꾸로 쓴 가격 범위는 바로잡아 보이고, 이어서 바꿔도 보이는 값 기준이다", async () => {
    const search = open("/?minPrice=30000&maxPrice=20000");
    expect(screen.getByLabelText("최소 가격")).toHaveValue("20000");
    const max = screen.getByLabelText("최대 가격");
    fireEvent.change(max, { target: { value: "40000" } });
    fireEvent.blur(max);
    await waitFor(() => expect(search()).toBe("?minPrice=20000&maxPrice=40000"));
  });

  it("가격대는 누르면 바로 적용하고, 다시 누르면 푼다", async () => {
    const search = open("/?q=a&minPrice=500");
    const range = screen.getByRole("button", { name: "10,000원 이하" });
    expect(range).toHaveAttribute("aria-pressed", "false");
    fireEvent.click(range);
    await waitFor(() => expect(search()).toBe("?q=a&maxPrice=10000"));
    await waitFor(() => expect(range).toHaveAttribute("aria-pressed", "true"));
    expect(screen.getByLabelText("최대 가격")).toHaveValue("10000");
    fireEvent.click(range);
    await waitFor(() => expect(search()).toBe("?q=a"));
  });

  it("적용된 조건을 보이고 하나씩 뺀다. 카테고리와 정렬은 그대로 둔다", async () => {
    const search = open(
      "/?q=a&category=digital&minPrice=1000&maxPrice=2000&sort=newest&inStockOnly=true",
    );
    fireEvent.click(screen.getByRole("button", { name: /^1,000원 ~ 2,000원\s*빼기/ }));
    await waitFor(() =>
      expect(search()).toBe("?q=a&category=digital&sort=newest&inStockOnly=true"),
    );
    fireEvent.click(await screen.findByRole("button", { name: /^품절 제외\s*빼기/ }));
    await waitFor(() => expect(search()).toBe("?q=a&category=digital&sort=newest"));
    fireEvent.click(screen.getByRole("button", { name: /^"a"\s*빼기/ }));
    await waitFor(() => expect(search()).toBe("?category=digital&sort=newest"));
  });

  it("좁은 화면에서는 필터 버튼을 눌러야 조건이 보인다", async () => {
    vi.spyOn(window, "matchMedia").mockImplementation(
      (query) =>
        Object.assign(new EventTarget(), { matches: false, media: query }) as MediaQueryList,
    );
    const search = open("/");
    expect(screen.queryByLabelText("품절 제외")).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "필터" }));
    fireEvent.click(screen.getByLabelText("품절 제외"));
    await waitFor(() => expect(search()).toBe("?inStockOnly=true"));
    fireEvent.click(screen.getByRole("button", { name: "결과 보기" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
  });

  it("초기화는 조건이 있을 때만 보이고 모두 비운다", async () => {
    const search = open("/?q=a&minPrice=1000");
    fireEvent.click(screen.getByRole("link", { name: "초기화" }));
    await waitFor(() => expect(search()).toBe(""));
    expect(screen.getByLabelText("최소 가격")).toHaveValue("");
    expect(screen.queryByRole("link", { name: "초기화" })).not.toBeInTheDocument();
  });
});
