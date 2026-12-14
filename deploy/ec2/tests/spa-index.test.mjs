// CloudFront Function(spa-index.js) 확인: node --test deploy/ec2/tests/spa-index.test.mjs
// cloudfront-js-2.0 은 모듈이 아니라 handler 함수 하나라 파일을 그대로 읽어 함수로 만든다.
// FOLDERS 는 Terraform 이 앞에 붙이는 것과 같은 모양으로 넣는다 (cdn.tf)
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const FOLDERS = { "shop.example.com": "web", "admin.example.com": "admin", "auth.example.com": "auth" };
const source = readFileSync(new URL("../terraform/spa-index.js", import.meta.url), "utf8");
const handler = new Function(`var FOLDERS = ${JSON.stringify(FOLDERS)};\n${source}\nreturn handler;`)();
const run = (uri, host = "shop.example.com") => handler({ request: { uri, headers: { host: { value: host } } } });
const uriOf = (uri, host) => run(uri, host).uri;

test("화면 경로는 그 화면의 index.html", () => {
  for (const uri of ["/", "/orders", "/orders/0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b", "/products/", "/admin/stocks"]) {
    assert.equal(uriOf(uri), "/web/index.html", uri);
  }
  assert.equal(uriOf("/products/1", "admin.example.com"), "/admin/index.html");
  assert.equal(uriOf("/signin", "auth.example.com"), "/auth/index.html");
});

test("파일은 그 화면 폴더 안에서 그대로 (없으면 S3 가 404)", () => {
  for (const uri of ["/index.html", "/favicon.svg", "/assets/index-AbC123.js", "/assets/없는것.js", "/robots.txt"]) {
    assert.equal(uriOf(uri), `/web${uri}`, uri);
  }
  assert.equal(uriOf("/assets/a.js", "admin.example.com"), "/admin/assets/a.js");
});

test("Host 는 대소문자를 가리지 않는다", () => {
  assert.equal(uriOf("/", "Admin.Example.COM"), "/admin/index.html");
});

test("모르는 Host 는 404 (CloudFront 기본 주소 등)", () => {
  for (const host of ["d111111abcdef8.cloudfront.net", "evil.example.com", ""]) {
    assert.equal(run("/", host).statusCode, 404, host);
  }
  assert.equal(handler({ request: { uri: "/", headers: {} } }).statusCode, 404);
});

test("앞 경로의 점은 보지 않는다", () => {
  assert.equal(uriOf("/v1.2/orders"), "/web/index.html");
});

test("요청의 다른 값은 그대로", () => {
  const request = { uri: "/orders", headers: { host: { value: "shop.example.com" } }, querystring: { a: { value: "1" } } };
  const out = handler({ request });
  assert.deepEqual(out.headers, request.headers);
  assert.deepEqual(out.querystring, request.querystring);
});
