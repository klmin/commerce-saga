import { Button } from "@commerce/ui/button";
import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { useState } from "react";
import { Link, useSearchParams } from "react-router";

import { type SearchCriteria, SORTS, withFilter } from "@/lib/search";

/**
 * 검색 조건 (가격 범위·정렬·품절 제외). 정렬과 품절 제외는 고르는 즉시, 가격은 Enter 를 누르거나 칸을 벗어날 때 적용한다.
 * 조건은 URL 에 남아 새로고침·공유가 된다. 검색어는 헤더 검색창, 카테고리는 헤더 메뉴가 정하고 여기서는 그대로 둔다
 */
export function ProductFilters({ criteria }: { criteria: SearchCriteria | null }) {
  const [, setParams] = useSearchParams();
  const apply = (name: Parameters<typeof withFilter>[1], value: string | undefined) =>
    setParams((current) => withFilter(current, name, value));

  return (
    <div role="group" aria-label="검색 조건" className="flex flex-wrap items-end gap-2">
      <PriceInput
        id="search-min"
        label="최소 가격"
        value={criteria?.minPrice}
        onCommit={(v) => apply("minPrice", v)}
      />
      <PriceInput
        id="search-max"
        label="최대 가격"
        value={criteria?.maxPrice}
        onCommit={(v) => apply("maxPrice", v)}
      />
      <div className="flex flex-col gap-1">
        <Label htmlFor="search-sort">정렬</Label>
        <select
          id="search-sort"
          value={criteria?.sort ?? "relevance"}
          onChange={(e) =>
            apply("sort", e.target.value === "relevance" ? undefined : e.target.value)
          }
          className="h-9 rounded-md border border-input bg-transparent px-2 text-sm"
        >
          {Object.entries(SORTS).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
      </div>
      <div className="flex h-9 items-center gap-2">
        <input
          id="search-in-stock"
          type="checkbox"
          checked={criteria?.inStockOnly ?? false}
          onChange={(e) => apply("inStockOnly", e.target.checked ? "true" : undefined)}
          className="size-4"
        />
        <Label htmlFor="search-in-stock">품절 제외</Label>
      </div>
      {criteria && (
        <Button variant="ghost" asChild>
          <Link to="/">초기화</Link>
        </Button>
      )}
    </div>
  );
}

/** 쓰는 동안만 자기 값을 갖고, 그 밖에는 URL 의 값을 보인다 */
function PriceInput({
  id,
  label,
  value,
  onCommit,
}: {
  id: string;
  label: string;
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
    <div className="flex w-28 flex-col gap-1">
      <Label htmlFor={id}>{label}</Label>
      <Input
        id={id}
        inputMode="numeric"
        enterKeyHint="search"
        maxLength={9}
        value={draft ?? shown}
        onChange={(e) => setDraft(e.target.value.replace(/\D/g, ""))}
        onBlur={commit}
        onKeyDown={(e) => {
          if (e.key === "Enter") {
            commit();
          }
        }}
      />
    </div>
  );
}
