import js from "@eslint/js";
import prettier from "eslint-config-prettier/flat";
import reactHooks from "eslint-plugin-react-hooks";
import reactRefresh from "eslint-plugin-react-refresh";
import { defineConfig, globalIgnores } from "eslint/config";
import globals from "globals";
import tseslint from "typescript-eslint";

// workspace(apps/*, packages/*) 공통. next/ 는 자기 설정(eslint-config-next)을 쓴다
export default defineConfig([
  globalIgnores(["next/**", "**/dist/**", "**/playwright-report/**", "**/test-results/**"]),
  {
    files: ["**/*.{ts,tsx}"],
    extends: [
      js.configs.recommended,
      tseslint.configs.recommendedTypeChecked,
      reactHooks.configs.flat.recommended,
      reactRefresh.configs.vite,
    ],
    languageOptions: {
      globals: globals.browser,
      parserOptions: { projectService: true, tsconfigRootDir: import.meta.dirname },
    },
    rules: {
      "@typescript-eslint/no-unused-vars": [
        "error",
        { argsIgnorePattern: "^_", varsIgnorePattern: "^_" },
      ],
      // onClick·onSubmit 에 async 함수를 그대로 넘긴다. 실패는 함수 안에서 화면에 보인다
      "@typescript-eslint/no-misused-promises": [
        "error",
        { checksVoidReturn: { attributes: false } },
      ],
      // FormData 값의 타입은 string | File 이지만 우리 폼은 글자만 읽는다
      "@typescript-eslint/no-base-to-string": [
        "error",
        { ignoredTypeNames: ["Error", "RegExp", "URL", "URLSearchParams", "File"] },
      ],
    },
  },
  {
    // 테스트는 fetch 흉내에서 any 와 await 없는 async 를 쓴다
    files: ["**/*.test.{ts,tsx}"],
    rules: {
      "@typescript-eslint/no-unsafe-argument": "off",
      "@typescript-eslint/no-unsafe-assignment": "off",
      "@typescript-eslint/no-unsafe-member-access": "off",
      "@typescript-eslint/no-unsafe-return": "off",
      "@typescript-eslint/no-base-to-string": "off",
      "@typescript-eslint/require-await": "off",
    },
  },
  {
    // 공용 패키지는 컴포넌트와 함께 값·훅도 내보낸다(shadcn variants, 세션 훅). 앱의 빠른 새로고침 경계가 아니다
    files: ["packages/*/src/**/*.tsx"],
    rules: { "react-refresh/only-export-components": "off" },
  },
  {
    // 앱 진입점(라우터·QueryClient 를 만든다). 빠른 새로고침 대상이 아니다
    files: ["apps/*/src/main.tsx", "apps/*/src/app.tsx"],
    rules: { "react-refresh/only-export-components": "off" },
  },
  prettier,
]);
