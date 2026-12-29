import { Button } from "@commerce/ui/button";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton, ValueSkeleton } from "@commerce/ui/skeletons";
import { shortId } from "@commerce/bff/short-id";
import { useQuery } from "@tanstack/react-query";
import { cn } from "cn";
import { Link, useParams, useSearchParams } from "react-router";

import { isProductId } from "@/api/admin";
import {
  CUSTOMER_ORDERS_SIZE,
  type CustomerOrder,
  customerOrders,
  net,
  productSalesDays,
} from "@/api/sales";
import { DailyChart } from "@/components/daily-chart";
import {
  BuyerList,
  CustomerSalesList,
  PagedSales,
  ProductSalesList,
} from "@/components/sales-list";
import { count, formatTime, won } from "@/lib/format";
import { useCustomerNames, useProductNames } from "@/lib/names";

import { NotFoundPage } from "./not-found-page";
import { SalesNote } from "./stats-page";

function BackLink({ to, children }: { to: string; children: string }) {
  return (
    <Button variant="ghost" size="sm" asChild className="self-start">
      <Link to={to}>← {children}</Link>
    </Button>
  );
}

/** 계정별 매출 전체 */
export function CustomersPage() {
  return (
    <Page title="계정별 매출">
      <BackLink to="/stats">통계</BackLink>
      <Section title="계정별 매출">
        <PagedSales>{(list) => <CustomerSalesList {...list} />}</PagedSales>
        <SalesNote />
      </Section>
    </Page>
  );
}

/** 물품별 매출 전체 */
export function ProductSalesPage() {
  return (
    <Page title="물품별 매출">
      <BackLink to="/stats">통계</BackLink>
      <Section title="물품별 매출">
        <PagedSales>{(list) => <ProductSalesList {...list} />}</PagedSales>
        <ProductSalesNote />
      </Section>
    </Page>
  );
}

function ProductSalesNote() {
  return (
    <>
      <SalesNote />
      <p className="text-xs text-muted-foreground">
        쿠폰과 포인트는 주문 안의 상품 금액 비율로 나눠 뺍니다. 포인트를 쓴 주문을 일부만 취소하면
        현금부터 돌려주므로, 취소한 물품의 매출이 0원보다 작을 수 있습니다.
      </p>
    </>
  );
}

/** 상품 하나의 판매 추이와 산 회원 */
export function ProductStatsPage() {
  const { productId = "" } = useParams();
  if (!isProductId(productId)) {
    return <NotFoundPage />;
  }
  return <ProductStats key={productId} productId={productId} />;
}

function ProductStats({ productId }: { productId: string }) {
  const name = useProductNames([productId])(productId);
  const days = useQuery({
    queryKey: ["sales", "product-days", productId],
    queryFn: () => productSalesDays(productId),
  });
  return (
    <Page title="물품 매출">
      <BackLink to="/stats/products">물품별 매출</BackLink>
      <Section
        title={name}
        action={
          <Link
            to={`/products/${productId}`}
            className="shrink-0 text-sm underline underline-offset-4"
          >
            상품 관리
          </Link>
        }
      >
        {days.isPending ? (
          <ValueSkeleton />
        ) : days.isError ? (
          <LoadError error={days.error} retry={() => days.refetch()} />
        ) : (
          <div className="flex flex-col gap-6">
            <div className="flex flex-col gap-2">
              <h3 className="text-sm font-medium">날짜별 판매 수량</h3>
              <DailyChart
                days={days.data.map((day) => ({ date: day.date, value: day.sold }))}
                format={(n) => `${count(n)}개`}
              />
            </div>
            <div className="flex flex-col gap-2">
              <h3 className="text-sm font-medium">날짜별 매출</h3>
              <DailyChart
                days={days.data.map((day) => ({ date: day.date, value: net(day) }))}
                format={won}
              />
            </div>
          </div>
        )}
      </Section>
      <Section title="산 회원">
        <PagedSales keepScroll>
          {(list) => <BuyerList productId={productId} {...list} />}
        </PagedSales>
        <ProductSalesNote />
      </Section>
    </Page>
  );
}

const ORDER_STATUS: Record<string, string> = {
  PENDING: "진행 중",
  COMPLETED: "완료",
  CANCELLED: "취소",
};

/** 회원 한 명의 주문과 산 물품 */
export function CustomerPage() {
  const { userId = "" } = useParams();
  // 회원 id 도 UUID 다 (ADR 0018)
  if (!isProductId(userId)) {
    return <NotFoundPage />;
  }
  return <Customer key={userId} userId={userId} />;
}

function Customer({ userId }: { userId: string }) {
  const [params] = useSearchParams();
  const before = params.get("before");
  const nickname = useCustomerNames([userId])(userId);
  const orders = useQuery({
    queryKey: ["sales", "customer-orders", userId, before],
    queryFn: () => customerOrders(userId, before),
  });
  const productName = useProductNames(
    orders.data?.flatMap((order) => order.lines.map((line) => line.productId)) ?? [],
  );
  const last = orders.data?.length === CUSTOMER_ORDERS_SIZE ? orders.data.at(-1) : undefined;
  return (
    <Page title="회원 주문">
      <BackLink to="/stats/customers">계정별 매출</BackLink>
      <Section title={`${nickname} 님의 주문`}>
        {orders.isPending ? (
          <ListSkeleton rows={5} />
        ) : orders.isError ? (
          <LoadError error={orders.error} retry={() => orders.refetch()} />
        ) : orders.data.length === 0 ? (
          <p className="text-sm text-muted-foreground">주문이 없습니다.</p>
        ) : (
          <ul aria-label="주문" className="flex flex-col divide-y text-sm">
            {orders.data.map((order) => (
              <OrderRow key={order.orderId} order={order} productName={productName} />
            ))}
          </ul>
        )}
        <nav aria-label="쪽" className="flex gap-2 empty:hidden">
          {before && (
            <Button variant="outline" size="sm" asChild>
              <Link to={`/stats/customers/${userId}`}>처음으로</Link>
            </Button>
          )}
          {last && (
            <Button variant="outline" size="sm" asChild>
              <Link to={`?before=${last.orderId}`}>이전 주문</Link>
            </Button>
          )}
        </nav>
      </Section>
    </Page>
  );
}

function orderStatus({ status, awaitingPayment }: CustomerOrder): string {
  return awaitingPayment ? "결제 대기" : (ORDER_STATUS[status] ?? status);
}

function OrderRow({
  order,
  productName,
}: {
  order: CustomerOrder;
  productName: (id: string) => string;
}) {
  const discounts = [
    order.couponDiscount > 0 && `쿠폰 -${won(order.couponDiscount)}`,
    order.pointAmount > 0 && `포인트 -${won(order.pointAmount)}`,
  ].filter(Boolean);
  return (
    <li className="flex flex-col gap-2 py-3">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4">
        <span className="font-medium" title={order.orderId}>
          주문 #{shortId(order.orderId)} · {orderStatus(order)}
        </span>
        <span className="text-xs text-muted-foreground">{formatTime(order.createdAt)}</span>
      </div>
      <ul className="flex flex-col gap-1">
        {order.lines.map((line) => (
          <li key={line.productId} className="flex justify-between gap-4">
            <span
              className={cn(
                "min-w-0 break-words",
                line.cancelled && "text-muted-foreground line-through",
              )}
            >
              <Link to={`/stats/products/${line.productId}`} className="hover:underline">
                {productName(line.productId)}
              </Link>{" "}
              {count(line.quantity)}개
            </span>
            <span className="shrink-0 tabular-nums">
              {line.cancelled && <span className="text-xs text-muted-foreground">취소됨 </span>}
              {won(line.unitPrice * line.quantity)}
            </span>
          </li>
        ))}
      </ul>
      <p className="text-right">
        {discounts.length > 0 && (
          <span className="text-xs text-muted-foreground">{discounts.join(" · ")} </span>
        )}
        {/* 완료되지 않은 주문의 금액은 매출이 아니다 */}
        {order.status === "COMPLETED" ? "결제" : "주문 금액"}{" "}
        <strong className="tabular-nums">{won(order.paidAmount)}</strong>
      </p>
    </li>
  );
}
