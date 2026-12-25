/** 별점 표시. 소수는 별을 그만큼만 채운다. 값은 화면 읽기 프로그램에도 읽힌다 */
export function Stars({ value, className = "" }: { value: number; className?: string }) {
  return (
    <span role="img" aria-label={`5점 만점에 ${formatRating(value)}점`} className={className}>
      <span aria-hidden className="relative inline-block leading-none text-muted-foreground/30">
        ★★★★★
        <span
          className="absolute inset-y-0 left-0 overflow-hidden whitespace-nowrap text-amber-500"
          style={{ width: `${(value / 5) * 100}%` }}
        >
          ★★★★★
        </span>
      </span>
    </span>
  );
}

/** 4 → "4.0", 4.333 → "4.3" */
export function formatRating(value: number): string {
  return value.toFixed(1);
}
