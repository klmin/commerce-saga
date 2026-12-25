export interface DailyValue {
  /** "2026-12-25" (한국 시간) */
  date: string;
  value: number;
}

/** "2026-12-25" → "12월 25일" */
function dayLabel(date: string): string {
  const [, month, day] = date.split("-").map(Number);
  return `${month}월 ${day}일`;
}

/** 날짜별 막대그래프. 마지막 날이 오늘이다. 0 보다 작은 날(환불이 더 많은 날)은 막대 없이 값으로만 보인다 */
export function DailyChart({
  days,
  format,
}: {
  days: readonly DailyValue[];
  format: (value: number) => string;
}) {
  const max = Math.max(0, ...days.map((day) => day.value));
  return (
    <figure className="flex flex-col gap-1">
      <figcaption className="flex justify-between text-xs text-muted-foreground">
        <span>최근 {days.length}일</span>
        <span>가장 많은 날 {format(max)}</span>
      </figcaption>
      <ol className="flex h-28 items-end gap-0.5 border-b">
        {days.map((day, i) => {
          const label = `${dayLabel(day.date)} ${format(day.value)}`;
          return (
            // 막대가 낮은 날도 가리키기 쉽게 칸 전체가 툴팁 자리다
            <li key={day.date} title={label} className="group flex h-full flex-1 items-end">
              <span className="sr-only">{label}</span>
              <span
                aria-hidden
                className={`w-full rounded-t-sm group-hover:bg-primary ${i === days.length - 1 ? "bg-primary" : "bg-primary/40"}`}
                // 값이 있던 날은 아주 적어도 보이게 최소 높이를 둔다
                style={{ height: day.value > 0 ? `max(3px, ${(day.value / max) * 100}%)` : 0 }}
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
