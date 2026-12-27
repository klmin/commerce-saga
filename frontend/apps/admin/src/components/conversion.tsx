import { LoadError } from "@commerce/ui/page";
import { ValueSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";

import { getVisitors } from "@/api/admin";
import { getSales } from "@/api/sales";
import { DailyChart } from "@/components/daily-chart";
import { Stat, Stats } from "@/components/stat";
import {
  type Conversion as ConversionValue,
  conversionDays,
  conversionRate,
  percent,
  sumConversion,
} from "@/lib/conversion";
import { count } from "@/lib/format";

function ConversionStat({
  label,
  value,
  testId,
}: {
  label: string;
  value: ConversionValue;
  testId: string;
}) {
  return (
    <Stat
      label={label}
      value={percent(conversionRate(value))}
      note={`방문 ${count(value.visitors)}명 · 구매 ${count(value.buyers)}명`}
      testId={testId}
    />
  );
}

/** 하루 구매 전환율 = 구매한 회원 ÷ 방문자 (ADR 0056). 방문자는 Gateway, 구매자는 order 가 세어 화면에서 나눈다 */
export function Conversion() {
  const visitors = useQuery({ queryKey: ["visitors"], queryFn: getVisitors });
  const sales = useQuery({ queryKey: ["sales", "overview"], queryFn: getSales });
  const failed = [visitors, sales].find((query) => query.isError);
  if (failed?.error) {
    return <LoadError error={failed.error} retry={() => failed.refetch()} />;
  }
  if (!visitors.data || !sales.data) {
    return <ValueSkeleton />;
  }
  const days = conversionDays(visitors.data, sales.data.days);
  return (
    <div className="flex flex-col gap-4">
      <Stats>
        <ConversionStat
          label="오늘"
          value={sumConversion(days.slice(-1))}
          testId="conversion-today"
        />
        <ConversionStat
          label="어제"
          value={sumConversion(days.slice(-2, -1))}
          testId="conversion-yesterday"
        />
        <ConversionStat label="최근 30일" value={sumConversion(days)} testId="conversion-month" />
      </Stats>
      <DailyChart
        days={days.map((day) => ({ date: day.date, value: conversionRate(day) ?? 0 }))}
        format={percent}
      />
      <p className="text-xs text-muted-foreground">
        방문한 사람 중 그날 주문을 완료한 회원의 비율입니다. 여러 번 사도 한 명으로 셉니다. 최근
        30일은 날마다 센 수를 더해 나눕니다. 방문자가 어림값이라 전환율도 대략적인 값입니다.
      </p>
    </div>
  );
}
