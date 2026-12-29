import { ErrorAlertHost } from "@commerce/ui/error-alert";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, expect, it, vi } from "vitest";

import { ProductsPage } from "./products-page";

const PRODUCT = {
  id: "01900000-0000-7000-8000-000000000001",
  name: "새 상품",
  description: "",
  price: 1_000,
  onSale: true,
  categoryCode: "digital",
  imagePath: null,
};

let posted: string[];
let uploadStatus: number;

beforeEach(() => {
  posted = [];
  uploadStatus = 200;
  // jsdom 에는 미리보기 주소가 없다
  vi.stubGlobal(
    "URL",
    Object.assign(URL, { createObjectURL: () => "blob:preview", revokeObjectURL: () => {} }),
  );
  vi.stubGlobal("fetch", (input: string, init?: RequestInit) => {
    if (init?.method === "POST") {
      posted.push(input);
      return Promise.resolve(
        input.endsWith("/image")
          ? Response.json(PRODUCT, { status: uploadStatus })
          : Response.json(PRODUCT),
      );
    }
    return Promise.resolve(
      Response.json(
        input.includes("categories")
          ? [{ code: "digital", name: "디지털" }]
          : { items: [], hasNext: false },
      ),
    );
  });
});

afterEach(() => vi.unstubAllGlobals());

async function register(image?: File) {
  const router = createMemoryRouter(
    [
      { path: "/products", element: <ProductsPage /> },
      { path: "/products/:productId", element: <p>상품 상세 화면</p> },
    ],
    { initialEntries: ["/products"] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
      <ErrorAlertHost />
    </QueryClientProvider>,
  );
  const form = within(await screen.findByRole("form", { name: "상품 등록" }));
  fireEvent.change(form.getByLabelText("카테고리"), { target: { value: "digital" } });
  fireEvent.change(form.getByLabelText("상품 이름"), { target: { value: PRODUCT.name } });
  fireEvent.change(form.getByLabelText("가격 (원)"), { target: { value: "1000" } });
  if (image) {
    fireEvent.change(form.getByLabelText("대표 이미지 (선택)"), { target: { files: [image] } });
    // jsdom 의 FormData 는 테스트가 고른 파일을 싣지 않는다
    vi.stubGlobal(
      "FormData",
      class extends FormData {
        constructor(source?: HTMLFormElement) {
          super(source);
          if (source && image) {
            this.set("file", image);
          }
        }
      },
    );
  }
  fireEvent.click(form.getByRole("button", { name: "등록" }));
  return form;
}

const UPLOAD = `/api/admin/products/${PRODUCT.id}/image`;

it("이미지를 고르면 등록한 상품에 이어서 올린다", async () => {
  await register(new File(["png"], "a.png", { type: "image/png" }));
  expect(await screen.findByText("상품 상세 화면")).toBeInTheDocument();
  expect(posted).toEqual(["/api/admin/products", UPLOAD]);
});

it("이미지를 고르지 않아도 등록된다", async () => {
  await register();
  expect(await screen.findByText("상품 상세 화면")).toBeInTheDocument();
  expect(posted).toEqual(["/api/admin/products"]);
});

it("올릴 수 없는 파일이면 상품도 등록하지 않는다", async () => {
  const form = await register(new File(["gif"], "a.gif", { type: "image/gif" }));
  expect(await form.findByRole("alert")).toHaveTextContent("jpg·png·webp 이미지만");
  expect(posted).toEqual([]);
});

it("이미지만 실패하면 두 번 등록하지 않게 등록된 상품 화면으로 가서 알린다", async () => {
  uploadStatus = 503;
  await register(new File(["png"], "a.png", { type: "image/png" }));
  expect(await screen.findByText("이미지를 올리지 못했습니다")).toBeInTheDocument();
  expect(await screen.findByText("상품 상세 화면")).toBeInTheDocument();
  expect(posted).toEqual(["/api/admin/products", UPLOAD]);
});
