import { useSyncExternalStore } from "react";

/** CSS 미디어 조건이 맞는가. 같은 내용을 화면 폭에 따라 다른 자리에 한 번만 그릴 때 쓴다(모양만 바뀌면 CSS 로) */
export function useMediaQuery(query: string): boolean {
  return useSyncExternalStore(
    (notify) => {
      const media = window.matchMedia(query);
      media.addEventListener("change", notify);
      return () => media.removeEventListener("change", notify);
    },
    () => window.matchMedia(query).matches,
  );
}
