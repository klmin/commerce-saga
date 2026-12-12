// CloudFront Function (cloudfront-js-2.0, viewer request). S3 로 낸 화면의 기본 동작에만 붙인다 (cdn.tf, ADR 0039)
// SPA 화면 경로(/orders/1)는 S3 에 파일이 없으므로 index.html 을 낸다. 마지막 경로 조각에 점이 있으면 파일(/assets/x.js)로 보고 그대로
function handler(event) {
  var request = event.request;
  var uri = request.uri;
  var last = uri.substring(uri.lastIndexOf("/") + 1);
  if (last.indexOf(".") === -1) {
    request.uri = "/index.html";
  }
  return request;
}
