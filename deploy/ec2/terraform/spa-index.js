// CloudFront Function (cloudfront-js-2.0, viewer request). 배포 하나의 S3 기본 동작에만 붙인다 (cdn.tf, ADR 0042)
// FOLDERS(도메인 → 버킷의 화면 폴더)는 Terraform 이 이 파일 앞에 붙인다: var FOLDERS = {"shop.example.com":"web", ...};
// - Host 로 화면 폴더를 고른다. 모르는 Host(예: *.cloudfront.net 기본 주소)는 404
// - SPA 화면 경로(/orders/1)는 S3 에 파일이 없으므로 그 화면의 index.html. 마지막 경로 조각에 점이 있으면 파일(/assets/x.js)로 보고 그대로
// 여기서 바꾼 경로가 캐시 키가 되므로 세 화면의 /index.html 은 따로 캐시된다
function handler(event) {
  var request = event.request;
  var host = request.headers.host ? request.headers.host.value.toLowerCase() : "";
  var folder = FOLDERS[host];
  if (!folder) {
    return { statusCode: 404, statusDescription: "Not Found" };
  }
  var uri = request.uri;
  var last = uri.substring(uri.lastIndexOf("/") + 1);
  if (last.indexOf(".") === -1) {
    uri = "/index.html";
  }
  request.uri = "/" + folder + uri;
  return request;
}
