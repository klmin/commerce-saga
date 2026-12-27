import "react-day-picker/style.css";

import { cn } from "cn";
import { Popover } from "radix-ui";
import { type CSSProperties, useState } from "react";
import { DayPicker } from "react-day-picker";
import { ko } from "react-day-picker/locale";

import { Button } from "./button";

/** "2026-12-27" ↔ 달력의 날짜(보는 곳의 그날 0시). 달력 안에서만 Date 를 쓰므로 시간대가 끼어들지 않는다 */
function toDate(day: string): Date {
  const [year, month, date] = day.split("-").map(Number);
  return new Date(year, month - 1, date);
}

function toDay(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/** "2026년 12월 27일 (일)" */
function dayLabel(day: string): string {
  return toDate(day).toLocaleDateString("ko-KR", {
    year: "numeric",
    month: "long",
    day: "numeric",
    weekday: "short",
  });
}

const THEME = {
  "--rdp-accent-color": "var(--primary)",
  "--rdp-accent-background-color": "var(--accent)",
  "--rdp-day-width": "2.25rem",
  "--rdp-day-height": "2.25rem",
  "--rdp-day_button-width": "2.25rem",
  "--rdp-day_button-height": "2.25rem",
} as CSSProperties;

/**
 * 년월일 고르기. 누르면 달력이 열리고, 날을 고르면 닫힌다. 값은 "2026-12-27" 로 폼의 name 에 실린다.
 * min 보다 앞은 고를 수 없다. today 는 달력에 표시할 오늘(브라우저의 시간대와 다를 수 있어 받는다)
 */
export function DatePicker({
  id,
  name,
  label,
  value,
  onChange,
  today,
  min,
  className,
}: {
  id?: string;
  name: string;
  label: string;
  value: string;
  onChange: (day: string) => void;
  today: string;
  min?: string;
  className?: string;
}) {
  const [open, setOpen] = useState(false);
  const year = toDate(today).getFullYear();
  return (
    <Popover.Root open={open} onOpenChange={setOpen}>
      <input type="hidden" name={name} value={value} />
      <Popover.Trigger asChild>
        <Button
          id={id}
          type="button"
          variant="outline"
          aria-label={`${label} ${dayLabel(value)}`}
          className={cn("justify-between font-normal tabular-nums", className)}
        >
          {dayLabel(value)}
          <span aria-hidden className="text-xs text-muted-foreground">
            ▾
          </span>
        </Button>
      </Popover.Trigger>
      <Popover.Portal>
        <Popover.Content
          align="start"
          sideOffset={4}
          collisionPadding={8}
          aria-label={`${label} 고르기`}
          className="z-50 animate-in rounded-lg border bg-popover p-3 text-sm text-popover-foreground shadow-md fade-in-0"
        >
          <DayPicker
            autoFocus
            required
            mode="single"
            locale={ko}
            captionLayout="dropdown"
            startMonth={new Date(Math.min(year, toDate(value).getFullYear()), 0)}
            endMonth={new Date(Math.max(year + 5, toDate(value).getFullYear()), 11)}
            defaultMonth={toDate(value)}
            today={toDate(today)}
            disabled={min ? { before: toDate(min) } : undefined}
            selected={toDate(value)}
            onSelect={(date) => {
              onChange(toDay(date));
              setOpen(false);
            }}
            style={THEME}
          />
        </Popover.Content>
      </Popover.Portal>
    </Popover.Root>
  );
}
