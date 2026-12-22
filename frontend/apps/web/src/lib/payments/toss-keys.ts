/**
 * 토스 클라이언트 키 종류로 화면을 고른다 (ADR 0043). 키는 서버 설정(GET /payments/checkout)에서 온다.
 * - 결제위젯 연동 키(test_gck_…): 결제수단·약관을 화면 안에 그리는 결제위젯. 전자결제 신청(사업자) 뒤에 받는다
 * - API 개별 연동 키(test_ck_…): 결제 버튼 → 토스 결제창. 가입만 하면 받고 개발자센터 API 로그에 남는다
 * 비밀 키는 서버가 같은 세트로 가진다(배포가 짝을 검사한다)
 */
export type TossIntegration = "widget" | "window";

export function tossIntegration(clientKey: string): TossIntegration {
  return /^(test|live)_gck_/.test(clientKey) ? "widget" : "window";
}
