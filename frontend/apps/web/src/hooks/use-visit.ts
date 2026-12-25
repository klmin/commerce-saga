import { report } from "@commerce/bff/api";
import { useEffect } from "react";

let reported = false;

/**
 * 화면을 연 방문을 한 번 알린다 (하루 방문자 수, ADR 0048). 같은 브라우저인지는 Gateway 가 쿠키로 가린다.
 * CSRF 쿠키를 /api/me 응답으로 받은 뒤라야 하므로 SessionReady 안에서 쓴다
 */
export function useVisit(): void {
  useEffect(() => {
    if (!reported) {
      reported = true;
      void report("/api/visits");
    }
  }, []);
}
