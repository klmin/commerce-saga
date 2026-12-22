// CloudFront Function (viewer request, 서버 경로 동작): 브라우저가 보낸 X-Forwarded-Host·X-Forwarded-Prefix 를 지운다 (ADR 0042 3절).
// ALB 는 이 둘을 그대로 넘기고 auth-service 는 X-Forwarded-* 로 리다이렉트·쿠키 경로를 만든다(Caddy 가 하던 일, 설계 문서 7-3).
// X-Forwarded-For·Proto·Port 는 ALB 가 자기 값으로 쓴다
function handler(event) {
  var headers = event.request.headers;
  delete headers["x-forwarded-host"];
  delete headers["x-forwarded-prefix"];
  return event.request;
}
