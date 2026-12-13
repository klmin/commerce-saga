// CloudFront Function(spa-index.js) 확인: node --test deploy/ec2/tests/spa-index.test.mjs
// cloudfront-js-2.0 은 모듈이 아니라 handler 함수 하나라 파일을 그대로 읽어 함수로 만든다
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const source = readFileSync(new URL("../terraform/spa-index.js", import.meta.url), "utf8");
const handler = new Function(`${source}\nreturn handler;`)();
const uriOf = (uri) => handler({ request: { uri, headers: {} } }).uri;

test("화면 경로는 index.html", () => {
  for (const uri of ["/", "/orders", "/orders/0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b", "/products/", "/admin/stocks"]) {
    assert.equal(uriOf(uri), "/index.html", uri);
  }
});

test("파일은 그대로 (없으면 S3 가 404)", () => {
  for (const uri of ["/index.html", "/favicon.svg", "/assets/index-AbC123.js", "/assets/없는것.js", "/robots.txt"]) {
    assert.equal(uriOf(uri), uri, uri);
  }
});

test("앞 경로의 점은 보지 않는다", () => {
  assert.equal(uriOf("/v1.2/orders"), "/index.html");
});

test("요청의 다른 값은 그대로", () => {
  const request = { uri: "/orders", headers: { host: { value: "shop.example.com" } }, querystring: { a: { value: "1" } } };
  const out = handler({ request });
  assert.deepEqual(out.headers, request.headers);
  assert.deepEqual(out.querystring, request.querystring);
});
