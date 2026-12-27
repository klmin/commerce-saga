import type { VisitorDay } from "@/api/admin";
import type { SalesOverview } from "@/api/sales";

export interface Conversion {
  visitors: number;
  buyers: number;
}

export interface ConversionDay extends Conversion {
  date: string;
}

/** 날짜로 짝지은 방문자와 구매자. 방문자 기준이라 방문 기록이 없는 날(방문자를 세기 전)은 구매자도 뺀다 */
export function conversionDays(
  visitors: readonly VisitorDay[],
  sales: SalesOverview["days"],
): ConversionDay[] {
  const buyers = new Map(sales.map((day) => [day.date, day.buyers]));
  return visitors.map(({ date, visitors }) => ({
    date,
    visitors,
    buyers: visitors > 0 ? (buyers.get(date) ?? 0) : 0,
  }));
}

export function sumConversion(days: readonly Conversion[]): Conversion {
  return days.reduce<Conversion>(
    (a, b) => ({ visitors: a.visitors + b.visitors, buyers: a.buyers + b.buyers }),
    { visitors: 0, buyers: 0 },
  );
}

/** 구매 전환율(%) = 구매자 ÷ 방문자. 방문자가 없으면 null */
export function conversionRate({ visitors, buyers }: Conversion): number | null {
  return visitors > 0 ? (buyers / visitors) * 100 : null;
}

export function percent(rate: number | null): string {
  return rate === null
    ? "-"
    : `${rate.toLocaleString("ko-KR", { minimumFractionDigits: 1, maximumFractionDigits: 1 })}%`;
}
