import { z } from "zod";

// 닫은 팝업 (ADR 0059). 이 브라우저에만 둔다: 닫기는 탭을 닫을 때까지, 오늘 하루 보지 않기는 한국의 자정까지

const KEY = "hidden-popups";
const saved = z.object({ day: z.string(), ids: z.array(z.string()) });

function kstToday(): string {
  return new Date().toLocaleDateString("sv-SE", { timeZone: "Asia/Seoul" });
}

/** 저장소를 막은 브라우저이거나 어제 것이면 없는 것으로 본다 */
function read(storage: () => Storage): string[] {
  try {
    const { day, ids } = saved.parse(JSON.parse(storage().getItem(KEY) ?? ""));
    return day === kstToday() ? ids : [];
  } catch {
    return [];
  }
}

export function hiddenPopups(): string[] {
  return [...read(() => localStorage), ...read(() => sessionStorage)];
}

export function hidePopup(id: string, until: "visit" | "today"): void {
  const storage = () => (until === "today" ? localStorage : sessionStorage);
  try {
    storage().setItem(KEY, JSON.stringify({ day: kstToday(), ids: [...read(storage), id] }));
  } catch {
    // 저장하지 못하면 다음에 홈을 열 때 다시 뜬다
  }
}
