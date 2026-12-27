import { LoadError, Page, Section } from "@commerce/ui/page";
import { ValueSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";

import { getSales, net, type OrderSales, sum } from "@/api/sales";
import { Conversion } from "@/components/conversion";
import { DailyChart } from "@/components/daily-chart";
import { CustomerSalesList, ProductSalesList } from "@/components/sales-list";
import { Stat, Stats } from "@/components/stat";
import { Visitors } from "@/components/visitors";
import { count, won } from "@/lib/format";

/** 통계 첫 화면의 순위 수 */
const TOP = 5;

function SalesStat({ label, sales, testId }: { label: string; sales: OrderSales; testId: string }) {
  return (
    <Stat
      label={label}
      value={won(net(sales))}
      note={
        <>
          주문 {count(sales.orders)}건
          {sales.refunded > 0 && (
            <>
              <br />
              환불 {won(sales.refunded)}
            </>
          )}
        </>
      }
      testId={testId}
    />
  );
}

function SalesOverview() {
  const sales = useQuery({ queryKey: ["sales", "overview"], queryFn: getSales });
  if (sales.isPending) {
    return <ValueSkeleton />;
  }
  if (sales.isError) {
    return <LoadError error={sales.error} retry={() => sales.refetch()} />;
  }
  const { days, total } = sales.data;
  return (
    <div className="flex flex-col gap-6">
      <Stats>
        <SalesStat label="오늘" sales={sum(days.slice(-1))} testId="sales-today" />
        <SalesStat label="어제" sales={sum(days.slice(-2, -1))} testId="sales-yesterday" />
        <SalesStat label="최근 30일" sales={sum(days)} testId="sales-month" />
        <SalesStat label="전체 기간" sales={total} testId="sales-total" />
      </Stats>
      <div className="flex flex-col gap-2">
        <h3 className="text-sm font-medium">날짜별 매출</h3>
        <DailyChart days={days.map((day) => ({ date: day.date, value: net(day) }))} format={won} />
      </div>
      <div className="flex flex-col gap-2">
        <h3 className="text-sm font-medium">날짜별 주문</h3>
        <DailyChart
          days={days.map((day) => ({ date: day.date, value: day.orders }))}
          format={(n) => `${count(n)}건`}
        />
      </div>
      <SalesNote />
    </div>
  );
}

export function SalesNote() {
  return (
    <p className="text-xs text-muted-foreground">
      테스트 결제 기준이라 실제로 들어온 돈이 아닙니다. 쿠폰과 포인트를 뺀 결제 금액에서,
      취소·반품이 끝난 날에 환불 금액을 뺍니다(한국 시간).
    </p>
  );
}

function AllLink({ to }: { to: string }) {
  return (
    <Link to={to} className="shrink-0 text-sm font-normal underline underline-offset-4">
      전체 보기
    </Link>
  );
}

export function StatsPage() {
  return (
    <Page title="통계">
      <Section title="매출">
        <SalesOverview />
      </Section>
      <Section title="물품별 매출 (최근 30일)" action={<AllLink to="/stats/products" />}>
        <ProductSalesList period="LAST_30_DAYS" size={TOP} />
      </Section>
      <Section title="계정별 매출 (최근 30일)" action={<AllLink to="/stats/customers" />}>
        <CustomerSalesList period="LAST_30_DAYS" size={TOP} />
      </Section>
      <Section title="방문자">
        <Visitors />
      </Section>
      <Section title="구매 전환율">
        <Conversion />
      </Section>
    </Page>
  );
}
