import { LoadError } from "@commerce/ui/page";
import { ValueSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";

import { getVisitors } from "@/api/admin";
import { DailyChart } from "@/components/daily-chart";
import { count } from "@/lib/format";

/** 오늘 방문자 수와 최근 30일 막대그래프 (ADR 0048) */
export function Visitors() {
  const visitors = useQuery({ queryKey: ["visitors"], queryFn: getVisitors });
  if (visitors.isPending) {
    return <ValueSkeleton />;
  }
  if (visitors.isError) {
    return <LoadError error={visitors.error} retry={() => visitors.refetch()} />;
  }
  const days = visitors.data;
  const today = days.at(-1)?.visitors ?? 0;
  const yesterday = days.at(-2)?.visitors ?? 0;
  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-baseline gap-x-3">
        <p className="text-2xl font-semibold" data-testid="visitors-today">
          {count(today)}명
        </p>
        <p className="text-sm text-muted-foreground">어제 {count(yesterday)}명</p>
      </div>
      <DailyChart
        days={days.map((day) => ({ date: day.date, value: day.visitors }))}
        format={(n) => `${count(n)}명`}
      />
      <p className="text-xs text-muted-foreground">
        같은 브라우저는 하루에 한 명으로 셉니다(한국 시간). 검색 로봇은 알려진 것만 뺀 어림값입니다.
      </p>
    </div>
  );
}
