import { Button } from "@commerce/ui/button";
import { useInfiniteQuery, useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";

import { myPointBalance } from "@/api/points";
import { listProducts, searchProducts, stocksByProduct } from "@/api/products";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton, ValueSkeleton } from "@commerce/ui/skeletons";
import { ApiError } from "@commerce/bff/api";
import { useSignedIn } from "@commerce/bff/session";
import { AppliedFilters, ProductFilters, SortSelect } from "@/components/product-filters";
import { ProductImage } from "@/components/product-image";
import { useAddToCart } from "@/hooks/use-add-to-cart";
import { useCategories } from "@/hooks/use-categories";
import { type Product, won } from "@/lib/products";
import { parseSearch, type SearchCriteria } from "@/lib/search";
import { stockLabel, stockState, stockStateOf } from "@/lib/stock";

/** 목록 한 쪽. total 은 검색으로 읽었을 때만, nextPage 는 다음 쪽이 있을 때만 */
type Listing = { products: Product[]; total?: number; nextPage?: number; notice?: string };

/**
 * 목록은 조건이 없어도 search-service 로 읽는다(ADR 0010·0025): 결과에 품절 여부(inStock)가 함께 와서 상품마다 재고를
 * 묻지 않는다. 검색 저장소가 멈추면(503) product-service 전체 목록 + 상품별 재고로 대신 보여 준다: 상품을 볼 수 있어야 한다.
 * 이어 보는 쪽(page > 0)은 대신할 목록이 없어 오류를 그대로 던진다: 앞서 읽은 상품은 화면에 남는다
 */
async function loadListing(criteria: SearchCriteria | null, page: number): Promise<Listing> {
  try {
    const { items, total, nextPage } = await searchProducts(criteria, page);
    if (!criteria && page === 0 && items.length === 0) {
      // 조건 없는 전체 목록이 비었으면 색인이 아직 채워지지 않은 것(처음 띄운 직후 CDC 적재 중)이라 product 목록으로 보인다
      return { products: await listProducts() };
    }
    return { products: items, total, nextPage };
  } catch (e) {
    if (page > 0) {
      throw e;
    }
    if (e instanceof ApiError && e.status === 503) {
      return {
        products: await listProducts(),
        notice: criteria ? "검색을 잠시 사용할 수 없어 전체 상품을 보여 드립니다." : undefined,
      };
    }
    if (e instanceof ApiError && e.status === 400) {
      return { products: [], total: 0, notice: e.message };
    }
    throw e;
  }
}

/** 이어 읽는 사이 상품이 늘거나 순서가 바뀌면 앞쪽 상품이 다음 쪽에 또 나올 수 있다 */
function mergePages(pages: Listing[]): Product[] {
  return [...new Map(pages.flatMap((p) => p.products).map((p) => [p.id, p])).values()];
}

/** 가입 직후에는 포인트 계정이 아직 없을 수 있다: auth.events 로 몇 초 안에 생긴다 (시나리오 13) */
export function PointBalance() {
  const balance = useQuery({ queryKey: ["points", "balance"], queryFn: myPointBalance });
  if (balance.isPending) {
    return <ValueSkeleton />;
  }
  if (balance.isError) {
    return <LoadError error={balance.error} retry={() => balance.refetch()} />;
  }
  if (balance.data === null) {
    return (
      <p className="text-sm text-muted-foreground">
        포인트 계정을 만드는 중입니다. 잠시 뒤 새로고침해 주세요.
      </p>
    );
  }
  return <p className="text-2xl font-semibold">{balance.data.toLocaleString("ko-KR")}P</p>;
}

function ProductList({ products }: { products: Product[] }) {
  const { add, adding } = useAddToCart();
  const categories = useCategories();
  // 검색 결과면 inStock 이 함께 온다. product 목록(검색 503 대체)일 때만 상품별 재고를 읽는다
  const fromSearch = products.every((p) => p.inStock !== undefined);
  const stocks = useQuery({
    queryKey: ["stocks", products.map((p) => p.id)],
    queryFn: () => stocksByProduct(products),
    enabled: !fromSearch,
  });

  return (
    <ul aria-label="상품 목록" className="grid grid-cols-2 gap-4 lg:grid-cols-3 xl:grid-cols-4">
      {products.map((p) => {
        const state =
          p.inStock !== undefined
            ? stockStateOf(p.inStock)
            : stockState(stocks.data?.[p.id], stocks.isPending);
        const detail = `/products/${encodeURIComponent(p.id)}`;
        const category = categories.data?.find((c) => c.code === p.categoryCode)?.name;
        return (
          <li
            key={p.id}
            className="flex flex-col overflow-hidden rounded-lg border bg-card text-card-foreground shadow-xs"
          >
            {/* 이미지도 상세로 가지만 이름 링크와 같은 곳이라 탭 순서·읽기에서는 뺀다 */}
            <Link to={detail} tabIndex={-1} aria-hidden="true" className="relative block">
              <ProductImage product={p} decorative className="w-full rounded-none" />
              {state.kind === "soldOut" && (
                <span className="absolute top-2 left-2 rounded bg-foreground/80 px-2 py-0.5 text-xs font-medium text-background">
                  품절
                </span>
              )}
            </Link>
            <div className="flex flex-1 flex-col gap-1 p-3">
              {category && <span className="text-xs text-muted-foreground">{category}</span>}
              <h3 className="line-clamp-2 font-medium">
                <Link to={detail} className="hover:underline">
                  {p.name}
                </Link>
              </h3>
              <p className="font-semibold">{won(p.price)}</p>
              <p
                className={`text-xs ${
                  state.kind === "soldOut" || state.kind === "low"
                    ? "text-destructive"
                    : "text-muted-foreground"
                }`}
              >
                {stockLabel(state)}
              </p>
              <div className="mt-auto flex gap-2 pt-2">
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  className="flex-1"
                  aria-label={`${p.name} 장바구니 담기`}
                  disabled={adding !== undefined}
                  onClick={() => add(p.id)}
                >
                  담기
                </Button>
                {state.kind === "soldOut" ? (
                  // 품절이면 주문하지 않는다 (ADR 0025). 서버도 주문 전에 확인해 409
                  <Button size="sm" variant="outline" className="flex-1" disabled>
                    품절
                  </Button>
                ) : (
                  <Button size="sm" className="flex-1" asChild>
                    <Link to={`/orders/new?productId=${encodeURIComponent(p.id)}`}>주문</Link>
                  </Button>
                )}
              </div>
            </div>
          </li>
        );
      })}
    </ul>
  );
}

function ProductSection() {
  const [params] = useSearchParams();
  const criteria = parseSearch(Object.fromEntries(params));
  const listing = useInfiniteQuery({
    queryKey: ["listing", criteria],
    queryFn: ({ pageParam }) => loadListing(criteria, pageParam),
    initialPageParam: 0,
    getNextPageParam: (last) => last.nextPage,
  });
  const first = listing.data?.pages[0];
  const products = mergePages(listing.data?.pages ?? []);
  return (
    <div className="flex flex-col gap-4 md:flex-row md:gap-8">
      <ProductFilters criteria={criteria} />
      <div className="flex min-w-0 flex-1 flex-col gap-4">
        <div className="flex items-center justify-between gap-4">
          <p className="text-sm text-muted-foreground">
            {first?.total !== undefined &&
              `${criteria ? "검색 결과" : "상품"} ${first.total.toLocaleString("ko-KR")}개`}
          </p>
          <SortSelect criteria={criteria} />
        </div>
        <AppliedFilters criteria={criteria} />
        {listing.isPending ? (
          <ListSkeleton rows={4} />
        ) : !first ? (
          <LoadError error={listing.error} retry={() => listing.refetch()} />
        ) : (
          <>
            {first.notice && (
              <p role="alert" className="text-sm text-muted-foreground">
                {first.notice}
              </p>
            )}
            {first.total === 0 && !first.notice && (
              <p className="text-sm">조건에 맞는 상품이 없습니다. 조건을 줄여 보세요.</p>
            )}
            <ProductList products={products} />
            {listing.isFetchNextPageError && (
              <p role="alert" className="text-center text-sm text-destructive">
                상품을 더 불러오지 못했습니다. 다시 눌러 주세요.
              </p>
            )}
            {listing.hasNextPage && (
              <Button
                type="button"
                variant="outline"
                className="self-center"
                disabled={listing.isFetching}
                onClick={() => void listing.fetchNextPage()}
              >
                {listing.isFetchingNextPage ? "불러오는 중..." : "상품 더 보기"}
              </Button>
            )}
          </>
        )}
      </div>
    </div>
  );
}

/** 목록 제목: 고른 카테고리 이름(모르는 코드는 "상품")과 검색어 */
function useListingTitle(): string {
  const [params] = useSearchParams();
  const categories = useCategories();
  const criteria = parseSearch(Object.fromEntries(params));
  const category = criteria?.category
    ? categories.data?.find((c) => c.code === criteria.category)?.name
    : undefined;
  const base = category ?? "상품";
  return criteria?.q ? `${base} · "${criteria.q}" 검색` : base;
}

export function HomePage() {
  const title = useListingTitle();
  const signedIn = useSignedIn();
  return (
    <Page wide>
      {signedIn && (
        <Section title="내 포인트">
          <PointBalance />
        </Section>
      )}
      {/* 고른 카테고리·검색어가 바뀌는 목록 제목 (화면 읽기 프로그램이 제목으로 찾게) */}
      <Section title={<h2>{title}</h2>}>
        <p className="text-sm text-muted-foreground">
          가격과 재고는 주문할 때 다시 확인합니다. 그사이 가격이 바뀌면 바뀐 가격을 보여 드리고
          확인을 받고, 재고가 모자라면 주문을 받지 않습니다.
        </p>
        <ProductSection />
      </Section>
    </Page>
  );
}
