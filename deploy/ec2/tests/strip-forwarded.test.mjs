// CloudFront Function(strip-forwarded.js) 확인: node --test deploy/ec2/tests/strip-forwarded.test.mjs
// cloudfront-js-2.0 은 모듈이 아니라 handler 함수 하나라 파일을 그대로 읽어 함수로 만든다. 헤더 이름은 CloudFront 가 소문자로 준다
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const source = readFileSync(new URL("../terraform/strip-forwarded.js", import.meta.url), "utf8");
const handler = new Function(`${source}\nreturn handler;`)();

test("브라우저가 보낸 X-Forwarded-Host·Prefix 를 지운다", () => {
  const out = handler({
    request: {
      uri: "/oauth2/authorize",
      headers: {
        host: { value: "auth.example.com" },
        "x-forwarded-host": { value: "evil.example" },
        "x-forwarded-prefix": { value: "/evil" },
      },
    },
  });
  assert.deepEqual(out.headers, { host: { value: "auth.example.com" } });
});

test("다른 헤더·경로·쿼리는 그대로, 없어도 된다", () => {
  const request = {
    uri: "/api/me",
    headers: { host: { value: "shop.example.com" }, cookie: { value: "SESSION=1" }, "x-forwarded-for": { value: "1.2.3.4" } },
    querystring: { a: { value: "1" } },
  };
  const out = handler({ request: structuredClone(request) });
  assert.deepEqual(out, request);
});
