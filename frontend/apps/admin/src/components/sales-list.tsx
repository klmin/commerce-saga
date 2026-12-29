import { Button } from "@commerce/ui/button";
import { LoadError } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { Link, useSearchParams } from "react-router";

import {
  buyersPage,
  customerSalesPage,
  net,
  type Period,
  PERIOD_LABEL,
  periodOf,
  PERIODS,
  productSalesPage,
} from "@/api/sales";
import { count, formatDay, pageNumber, won } from "@/lib/format";
import { useCustomerNames, useProductNames } from "@/lib/names";

/** 한 쪽에 보일 수 */
export const PAGE_SIZE = 20;

interface Row {
  id: string;
  to: string;
  name: string;
  detail: string;
  amount: number;
}

interface ListProps {
  period: Period;
  page?: number;
  size?: number;
  /** 쪽 → 주소. 있으면 목록 아래에 이전·다음을 보인다 */
  pageTo?: (page: number) => string;
  /** 화면 아래쪽에 있는 목록이면 쪽을 넘겨도 보던 자리를 지킨다 */
  keepScroll?: boolean;
}

const customerPath = (userId: string) => `/stats/customers/${userId}`;

/** 회원별 순매출 */
export function CustomerSalesList({ period, page = 0, size = PAGE_SIZE, pageTo }: ListProps) {
  const sales = useQuery({
    queryKey: ["sales", "customers", period, page, size],
    queryFn: () => customerSalesPage(period, page, size),
  });
  const name = useCustomerNames(sales.data?.items.map((c) => c.userId) ?? []);
  return (
    <SalesList
      label="계정별 매출"
      query={sales}
      page={page}
      pageTo={pageTo}
      rows={sales.data?.items.map((c) => ({
        id: c.userId,
        to: customerPath(c.userId),
        name: name(c.userId),
        detail: [
          `주문 ${count(c.orders)}건`,
          ...paidAndRefunded(c),
          lastOrder(c.lastOrderedAt),
        ].join(" · "),
        amount: net(c),
      }))}
    />
  );
}

/** 상품별 순매출 */
export function ProductSalesList({ period, page = 0, size = PAGE_SIZE, pageTo }: ListProps) {
  const sales = useQuery({
    queryKey: ["sales", "products", period, page, size],
    queryFn: () => productSalesPage(period, page, size),
  });
  const name = useProductNames(sales.data?.items.map((p) => p.productId) ?? []);
  return (
    <SalesList
      label="물품별 매출"
      query={sales}
      page={page}
      pageTo={pageTo}
      rows={sales.data?.items.map((p) => ({
        id: p.productId,
        to: `/stats/products/${p.productId}`,
        name: name(p.productId),
        detail: [units(p, "판매"), ...paidAndRefunded(p)].join(" · "),
        amount: net(p),
      }))}
    />
  );
}

/** 상품 하나를 산 회원 */
export function BuyerList({
  productId,
  period,
  page = 0,
  size = PAGE_SIZE,
  pageTo,
  keepScroll,
}: ListProps & { productId: string }) {
  const sales = useQuery({
    queryKey: ["sales", "buyers", productId, period, page, size],
    queryFn: () => buyersPage(productId, period, page, size),
  });
  const name = useCustomerNames(sales.data?.items.map((b) => b.userId) ?? []);
  return (
    <SalesList
      label="산 회원"
      query={sales}
      page={page}
      pageTo={pageTo}
      keepScroll={keepScroll}
      rows={sales.data?.items.map((b) => ({
        id: b.userId,
        to: customerPath(b.userId),
        name: name(b.userId),
        detail: [units(b, "구매"), ...paidAndRefunded(b), lastOrder(b.lastOrderedAt)].join(" · "),
        amount: net(b),
      }))}
    />
  );
}

function units(
  { sold, returned }: { sold: number; returned: number },
  verb: "판매" | "구매",
): string {
  return `${count(sold)}개 ${verb}${returned ? ` · ${count(returned)}개 취소` : ""}`;
}

/** 환불이 없으면 결제 금액이 순매출과 같아 적지 않는다 */
function paidAndRefunded({ paid, refunded }: { paid: number; refunded: number }): string[] {
  return refunded ? [`결제 ${won(paid)}`, `환불 ${won(refunded)}`] : [];
}

function lastOrder(at: string | null): string {
  return at ? `마지막 주문 ${formatDay(at)}` : "기간 안의 주문 없음";
}

function SalesList({
  label,
  query,
  rows,
  page,
  pageTo,
  keepScroll,
}: {
  label: string;
  page: number;
  pageTo: ListProps["pageTo"];
  keepScroll?: boolean;
  query: { data?: { hasNext: boolean }; error: unknown; refetch: () => unknown };
  rows?: Row[];
}) {
  if (query.error && !rows) {
    return <LoadError error={query.error} retry={() => void query.refetch()} />;
  }
  if (!rows) {
    return <ListSkeleton rows={5} />;
  }
  return (
    <div className="flex flex-col gap-3">
      {rows.length === 0 ? (
        <p className="text-sm text-muted-foreground">이 기간에는 매출이 없습니다.</p>
      ) : (
        <ul aria-label={label} className="flex flex-col divide-y text-sm">
          {rows.map((row) => (
            <li key={row.id}>
              <Link
                to={row.to}
                className="flex items-center justify-between gap-4 rounded-sm py-3 hover:bg-muted/60"
              >
                <span className="flex min-w-0 flex-col gap-0.5">
                  <span className="truncate font-medium" title={row.id}>
                    {row.name}
                  </span>
                  <span className="text-xs text-muted-foreground">{row.detail}</span>
                </span>
                <span className="shrink-0 font-semibold tabular-nums">{won(row.amount)}</span>
              </Link>
            </li>
          ))}
        </ul>
      )}
      {pageTo && (page > 0 || query.data?.hasNext) && (
        <nav aria-label="쪽" className="flex gap-2">
          {page > 0 && (
            <Button variant="outline" size="sm" asChild>
              <Link to={pageTo(page - 1)} preventScrollReset={keepScroll}>
                이전
              </Link>
            </Button>
          )}
          {query.data?.hasNext && (
            <Button variant="outline" size="sm" asChild>
              <Link to={pageTo(page + 1)} preventScrollReset={keepScroll}>
                다음
              </Link>
            </Button>
          )}
        </nav>
      )}
    </div>
  );
}

/** 주소의 ?period=·?page= 로 기간과 쪽을 고르는 목록 틀 */
export function PagedSales({
  keepScroll = false,
  children,
}: {
  keepScroll?: boolean;
  children: (
    list: Required<Pick<ListProps, "period" | "page" | "pageTo" | "keepScroll">>,
  ) => ReactNode;
}) {
  const [params] = useSearchParams();
  const period = periodOf(params.get("period"));
  const to = (p: Period, page: number) => `?period=${p}${page > 0 ? `&page=${page}` : ""}`;
  return (
    <div className="flex flex-col gap-3">
      <nav aria-label="기간" className="flex gap-1">
        {PERIODS.map((p) => (
          <Button key={p} variant={p === period ? "secondary" : "ghost"} size="sm" asChild>
            <Link
              to={to(p, 0)}
              aria-current={p === period ? "true" : undefined}
              preventScrollReset={keepScroll}
            >
              {PERIOD_LABEL[p]}
            </Link>
          </Button>
        ))}
      </nav>
      {children({
        period,
        page: pageNumber(params.get("page")),
        pageTo: (page) => to(period, page),
        keepScroll,
      })}
    </div>
  );
}
