import { Link } from "react-router";

/** 처리방침·약관 링크. 보던 화면을 잃지 않게 새 탭으로 연다 */
export function LegalLinks() {
  return (
    <nav aria-label="약관" className="flex gap-4">
      <Link to="/privacy" target="_blank" className="font-medium underline underline-offset-4">
        개인정보 처리방침
      </Link>
      <Link to="/terms" target="_blank" className="underline underline-offset-4">
        이용약관
      </Link>
    </nav>
  );
}
