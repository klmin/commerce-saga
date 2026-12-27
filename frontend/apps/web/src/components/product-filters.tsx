import { Button } from "@commerce/ui/button";
import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { Sheet } from "@commerce/ui/sheet";
import { useState } from "react";
import { Link, useSearchParams } from "react-router";

import { useMediaQuery } from "@/hooks/use-media-query";
import {
  type FilterChanges,
  PRICE_RANGES,
  priceRangeLabel,
  type SearchCriteria,
  SORTS,
  withFilters,
} from "@/lib/search";

type Props = { criteria: SearchCriteria | null };

/** 조건은 URL 에 남아 새로고침·공유가 된다. 바꿔도 보던 자리는 그대로 둔다. 카테고리는 헤더 메뉴가 정하고 여기서는 그대로 둔다 */
function useApplyFilters() {
  const [, setParams] = useSearchParams();
  return (changes: FilterChanges) =>
    setParams((current) => withFilters(current, changes), { preventScrollReset: true });
}

/**
 * 세부 조건 (가격·품절 제외). 넓은 화면은 목록 왼쪽, 좁은 화면은 "필터" 버튼으로 여는 창에 둔다.
 * 입력 칸이 두 벌이 되지 않게 CSS 로 숨기지 않고 한 곳에만 그린다
 */
export function ProductFilters({ criteria }: Props) {
  const wide = useMediaQuery("(min-width: 48rem)");
  if (wide) {
    return (
      <aside aria-label="필터" className="w-48 shrink-0">
        <FilterFields criteria={criteria} />
      </aside>
    );
  }
  return (
    <Sheet
      title="필터"
      trigger={
        <Button variant="outline" size="sm" className="self-start">
          필터
        </Button>
      }
      close={<Button>결과 보기</Button>}
    >
      <FilterFields criteria={criteria} />
    </Sheet>
  );
}

/** 품절 제외와 가격대는 고르는 즉시, 직접 쓴 가격은 Enter 를 누르거나 칸을 벗어날 때 적용한다 */
function FilterFields({ criteria }: Props) {
  const apply = useApplyFilters();
  const { minPrice, maxPrice } = criteria ?? {};

  return (
    <div className="flex flex-col gap-6">
      <fieldset className="flex min-w-0 flex-col gap-2">
        <legend className="mb-2 text-sm font-semibold">가격</legend>
        <div className="flex flex-wrap gap-1 md:flex-col">
          {PRICE_RANGES.map((range) => {
            const selected = range.minPrice === minPrice && range.maxPrice === maxPrice;
            return (
              <Button
                key={priceRangeLabel(range)}
                type="button"
                size="sm"
                variant={selected ? "secondary" : "ghost"}
                aria-pressed={selected}
                className="justify-start px-2 font-normal"
                // 고른 가격대를 다시 누르면 푼다
                onClick={() =>
                  apply({
                    minPrice: selected ? undefined : range.minPrice?.toString(),
                    maxPrice: selected ? undefined : range.maxPrice?.toString(),
                  })
                }
              >
                {priceRangeLabel(range)}
              </Button>
            );
          })}
        </div>
        <div className="flex items-center gap-1">
          <PriceInput
            label="최소 가격"
            placeholder="최소"
            value={minPrice}
            onCommit={(v) => apply({ minPrice: v })}
          />
          <span aria-hidden="true">~</span>
          <PriceInput
            label="최대 가격"
            placeholder="최대"
            value={maxPrice}
            onCommit={(v) => apply({ maxPrice: v })}
          />
        </div>
      </fieldset>
      <div className="flex items-center gap-2">
        <input
          id="search-in-stock"
          type="checkbox"
          checked={criteria?.inStockOnly ?? false}
          onChange={(e) => apply({ inStockOnly: e.target.checked ? "true" : undefined })}
          className="size-4"
        />
        <Label htmlFor="search-in-stock">품절 제외</Label>
      </div>
    </div>
  );
}

/** 정렬은 결과를 거르지 않고 순서만 바꾸므로 목록 바로 위에 둔다 */
export function SortSelect({ criteria }: Props) {
  const apply = useApplyFilters();
  return (
    <select
      aria-label="정렬"
      value={criteria?.sort ?? "relevance"}
      onChange={(e) => apply({ sort: e.target.value === "relevance" ? undefined : e.target.value })}
      className="h-9 rounded-md border border-input bg-transparent px-2 text-sm"
    >
      {Object.entries(SORTS).map(([value, label]) => (
        <option key={value} value={value}>
          {label}
        </option>
      ))}
    </select>
  );
}

/** 지금 적용된 조건. 하나씩 빼거나 "초기화"로 검색어·카테고리까지 모두 비운다 */
export function AppliedFilters({ criteria }: Props) {
  const apply = useApplyFilters();
  if (!criteria) {
    return null;
  }
  const price = priceRangeLabel(criteria);
  const applied: { label: string; without: FilterChanges }[] = [
    ...(criteria.q ? [{ label: `"${criteria.q}"`, without: { q: undefined } }] : []),
    ...(price ? [{ label: price, without: { minPrice: undefined, maxPrice: undefined } }] : []),
    ...(criteria.inStockOnly ? [{ label: "품절 제외", without: { inStockOnly: undefined } }] : []),
  ];
  return (
    <div role="group" aria-label="적용된 조건" className="flex flex-wrap items-center gap-2">
      {applied.map(({ label, without }) => (
        <Button
          key={label}
          type="button"
          size="sm"
          variant="secondary"
          className="h-7 max-w-full rounded-full px-3 text-xs"
          onClick={() => apply(without)}
        >
          <span className="truncate">{label}</span>
          <span className="sr-only"> 빼기</span>
          <span aria-hidden="true">✕</span>
        </Button>
      ))}
      <Button variant="ghost" size="sm" className="h-7 text-xs" asChild>
        <Link to="/">초기화</Link>
      </Button>
    </div>
  );
}

/** 쓰는 동안만 자기 값을 갖고, 그 밖에는 URL 의 값을 보인다 */
function PriceInput({
  label,
  placeholder,
  value,
  onCommit,
}: {
  label: string;
  placeholder: string;
  value: number | undefined;
  onCommit: (value: string | undefined) => void;
}) {
  const [draft, setDraft] = useState<string>();
  const shown = value === undefined ? "" : String(value);

  function commit() {
    if (draft !== undefined && draft !== shown) {
      onCommit(draft || undefined);
    }
    setDraft(undefined);
  }

  return (
    <Input
      aria-label={label}
      placeholder={placeholder}
      inputMode="numeric"
      enterKeyHint="search"
      maxLength={9}
      className="min-w-0 px-2"
      value={draft ?? shown}
      onChange={(e) => setDraft(e.target.value.replace(/\D/g, ""))}
      onBlur={commit}
      onKeyDown={(e) => {
        if (e.key === "Enter") {
          commit();
        }
      }}
    />
  );
}
