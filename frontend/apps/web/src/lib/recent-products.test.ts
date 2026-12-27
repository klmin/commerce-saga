import { beforeEach, expect, it, vi } from "vitest";

import { clearRecent, MAX_RECENT, readRecent, recentIds, recordRecent } from "./recent-products";

const id = (n: number) => `01900000-0000-7000-8000-${String(n).padStart(12, "0")}`;
const A = id(901);
const B = id(902);
const seen = (viewer: string | null) => recentIds(readRecent(), viewer);

beforeEach(() => localStorage.clear());

it("최근에 본 것부터, 다시 보면 맨 앞으로, 20개까지", () => {
  [1, 2, 1].forEach((n) => recordRecent(id(n), null));
  expect(seen(null)).toEqual([id(1), id(2)]);
  Array.from({ length: 30 }, (_, i) => recordRecent(id(i + 1), null));
  expect(seen(null)).toHaveLength(MAX_RECENT);
  expect(seen(null)[0]).toBe(id(30));
});

it("로그인하기 전에 본 상품은 이어지지만, 회원이 본 상품은 로그아웃하거나 다른 회원이면 보이지 않는다", () => {
  recordRecent(id(1), null);
  recordRecent(id(2), A);
  expect(seen(A)).toEqual([id(2), id(1)]);
  expect(seen(null)).toEqual([]);
  expect(seen(B)).toEqual([]);
  recordRecent(id(3), B);
  expect(seen(B)).toEqual([id(3)]);
  expect(seen(A)).toEqual([]);
});

it("저장된 값이 깨졌거나 저장소를 쓸 수 없으면 비어 있는 것으로 본다", () => {
  for (const raw of ["{", "[]", JSON.stringify({ owner: null, ids: ["x"] })]) {
    expect(recentIds(raw, null)).toEqual([]);
  }
  const blocked = () => {
    throw new DOMException("blocked", "SecurityError");
  };
  const spies = (["getItem", "setItem", "removeItem"] as const).map((m) =>
    vi.spyOn(Storage.prototype, m).mockImplementation(blocked),
  );
  expect(() => recordRecent(id(1), null)).not.toThrow();
  expect(clearRecent).not.toThrow();
  expect(seen(null)).toEqual([]);
  spies.forEach((spy) => spy.mockRestore());
});
