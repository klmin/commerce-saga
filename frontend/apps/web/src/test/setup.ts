import "@testing-library/jest-dom/vitest";

import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";

// vitest globals 를 쓰지 않아서 Testing Library 자동 정리가 동작하지 않는다. 테스트마다 렌더링한 화면을 지운다
afterEach(() => {
  cleanup();
});

// jsdom 에는 matchMedia 가 없다. 기본은 넓은 화면, 좁은 화면은 테스트가 바꿔 끼운다
window.matchMedia = (query: string) =>
  Object.assign(new EventTarget(), { matches: true, media: query }) as MediaQueryList;

// jsdom 에는 스크롤이 없다. 화면을 옮길 때마다 부르므로 빈 함수로 둔다
window.scrollTo = () => {};
