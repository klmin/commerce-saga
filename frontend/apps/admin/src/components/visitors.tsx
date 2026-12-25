import { LoadError } from "@commerce/ui/page";
import { ValueSkeleton } from "@commerce/ui/skeletons";
import { useQuery } from "@tanstack/react-query";

import { getVisitors, type VisitorDay } from "@/api/admin";

const count = (n: number) => `${n.toLocaleString("ko-KR")}명`;

/** "2026-12-25" → "12월 25일" */
function dayLabel(date: string): string {
  const [, month, day] = date.split("-").map(Number);
  return `${month}월 ${day}일`;
}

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
          {count(today)}
        </p>
        <p className="text-sm text-muted-foreground">어제 {count(yesterday)}</p>
      </div>
      <Chart days={days} />
      <p className="text-xs text-muted-foreground">
        같은 브라우저는 하루에 한 명으로 셉니다(한국 시간). 검색 로봇은 알려진 것만 뺀 어림값입니다.
      </p>
    </div>
  );
}

function Chart({ days }: { days: VisitorDay[] }) {
  const max = Math.max(...days.map((day) => day.visitors));
  return (
    <figure className="flex flex-col gap-1">
      <figcaption className="flex justify-between text-xs text-muted-foreground">
        <span>최근 {days.length}일</span>
        <span>가장 많은 날 {count(max)}</span>
      </figcaption>
      <ol className="flex h-28 items-end gap-0.5 border-b">
        {days.map((day, i) => {
          const label = `${dayLabel(day.date)} ${count(day.visitors)}`;
          return (
            // 막대가 낮은 날도 가리키기 쉽게 칸 전체가 툴팁 자리다
            <li key={day.date} title={label} className="group flex h-full flex-1 items-end">
              <span className="sr-only">{label}</span>
              <span
                aria-hidden
                className={`w-full rounded-t-sm group-hover:bg-primary ${i === days.length - 1 ? "bg-primary" : "bg-primary/40"}`}
                // 방문이 있던 날은 아주 적어도 보이게 최소 높이를 둔다
                style={{ height: day.visitors ? `max(3px, ${(day.visitors / max) * 100}%)` : 0 }}
              />
            </li>
          );
        })}
      </ol>
      <div className="flex justify-between text-xs text-muted-foreground" aria-hidden>
        <span>{dayLabel(days[0]?.date ?? "")}</span>
        <span>오늘</span>
      </div>
    </figure>
  );
}
