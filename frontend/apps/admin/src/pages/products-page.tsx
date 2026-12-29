import { Button } from "@commerce/ui/button";
import { showError } from "@commerce/ui/error-alert";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { Link, useNavigate, useSearchParams } from "react-router";

import {
  type Category,
  listAllProducts,
  listCategories,
  registerProduct,
  shortProductId,
  uploadProductImage,
} from "@/api/admin";
import { pageNumber, won } from "@/lib/format";
import { checkImageFile, parseRegisterInput } from "@/lib/product-input";

import { ProductThumb, RegisterProductForm, type SubmitResult } from "./product-forms";

function useCategories() {
  return useQuery({ queryKey: ["categories"], queryFn: listCategories, staleTime: Infinity });
}

function categoryName(categories: Category[] | undefined, code: string): string {
  return categories?.find((c) => c.code === code)?.name ?? code;
}

function ProductTable() {
  const categories = useCategories();
  const [params] = useSearchParams();
  const page = pageNumber(params.get("page"));
  const products = useQuery({
    queryKey: ["admin-products", page],
    queryFn: () => listAllProducts(page),
  });
  if (products.isPending) {
    return <ListSkeleton rows={5} />;
  }
  if (products.isError) {
    return <LoadError error={products.error} retry={() => products.refetch()} />;
  }
  return (
    <div className="flex flex-col gap-3">
      <ul aria-label="관리 상품 목록" className="flex flex-col divide-y text-sm">
        {products.data.items.map((p) => (
          <li key={p.id} className="flex items-center justify-between gap-2 py-2">
            <span className="flex min-w-0 items-center gap-3">
              <ProductThumb product={p} />
              <span className="flex min-w-0 flex-col">
                <span className="font-medium break-words">
                  <span className="text-muted-foreground" title={p.id}>
                    #{shortProductId(p.id)}
                  </span>{" "}
                  {p.name}
                </span>
                <span className="text-muted-foreground">
                  {categoryName(categories.data, p.categoryCode)} · {won(p.price)} ·{" "}
                  {p.onSale ? "판매 중" : "판매 중지"}
                </span>
              </span>
            </span>
            <Button variant="outline" size="sm" asChild>
              <Link to={`/products/${p.id}`} aria-label={`${p.name} 관리`}>
                관리
              </Link>
            </Button>
          </li>
        ))}
      </ul>
      <nav className="flex gap-2">
        {page > 0 && (
          <Button variant="ghost" size="sm" asChild>
            <Link to={`/products?page=${page - 1}`}>이전</Link>
          </Button>
        )}
        {products.data.hasNext && (
          <Button variant="ghost" size="sm" asChild>
            <Link to={`/products?page=${page + 1}`}>다음</Link>
          </Button>
        )}
      </nav>
    </div>
  );
}

export function ProductsPage() {
  const navigate = useNavigate();
  const categories = useCategories();

  async function register(formData: FormData): Promise<SubmitResult> {
    const input = parseRegisterInput(formData);
    if (!input.ok) {
      return { error: input.error };
    }
    // 파일을 고르지 않은 칸은 빈 File 로 온다
    const chosen = formData.get("file");
    const image = chosen instanceof File && chosen.name ? checkImageFile(chosen) : null;
    if (image && !image.ok) {
      return { error: image.error };
    }
    const product = await registerProduct(input.value);
    if (image) {
      // 상품은 이미 등록됐다. 실패해도 이 폼에 남기지 않아야 다시 눌러 같은 상품이 두 개가 되지 않는다
      await uploadProductImage(product.id, image.value).catch(() =>
        showError(
          "상품은 등록했습니다. 이 화면의 '대표 이미지'에서 이미지를 다시 올려 주세요.",
          "이미지를 올리지 못했습니다",
        ),
      );
    }
    void navigate(`/products/${product.id}`);
    return {};
  }

  return (
    <Page title="상품 관리">
      <Section title="상품 관리">
        <p className="text-sm text-muted-foreground">
          판매 중지 상품까지 모두 보입니다. 바꾸면 누가·언제·무엇을 바꿨는지 관리 이력에 함께
          남습니다. 검색에는 몇 초 뒤 반영됩니다.
        </p>
        <ProductTable />
      </Section>
      <Section title="상품 등록">
        {categories.isError ? (
          <LoadError error={categories.error} retry={() => categories.refetch()} />
        ) : categories.data ? (
          <RegisterProductForm categories={categories.data} onSubmit={register} />
        ) : (
          <ListSkeleton rows={2} />
        )}
      </Section>
    </Page>
  );
}
