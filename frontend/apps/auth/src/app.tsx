import { useEffect } from "react";
import { createBrowserRouter } from "react-router";

import { routerBasename } from "@/lib/base";
import { Page } from "@commerce/ui/page";
import { AccountPage } from "@/pages/account-page";
import { DevicesPage } from "@/pages/devices-page";
import { PrivacyPolicy, TermsOfService } from "@/pages/legal-documents";
import { PasswordResetPage } from "@/pages/password-reset-page";
import { RegisterPage } from "@/pages/register-page";
import { SignInPage } from "@/pages/signin-page";
import { SocialSignUpPage } from "@/pages/social-signup-page";

// 화면 경로는 /signin·/register·/password-reset·/social-signup·/my-account·/devices·/privacy·/terms. 서버 경로(login·signup·csrf·sessions·account·oauth2·social/ …)는 쓰지 않는다(설계 문서 7-1 경로 예약).
// 그 밖(/ 등 돌아갈 곳 없이 바로 온 주소)은 auth-service 의 GET login 이 정한다: 로그인했으면 역할로 고른 앱, 아니면 /signin

/** auth-service 의 GET login 으로 (상대 경로라 경로 방식이면 /auth/login). 기록을 남기지 않는다 */
function DirectVisit() {
  useEffect(() => window.location.replace("login"), []);
  return null;
}

export const router = createBrowserRouter(
  [
    { path: "/signin", element: <SignInPage /> },
    { path: "/register", element: <RegisterPage /> },
    { path: "/password-reset", element: <PasswordResetPage /> },
    { path: "/social-signup", element: <SocialSignUpPage /> },
    { path: "/my-account", element: <AccountPage /> },
    { path: "/devices", element: <DevicesPage /> },
    {
      path: "/privacy",
      element: (
        <Page title="개인정보 처리방침">
          <PrivacyPolicy />
        </Page>
      ),
    },
    {
      path: "/terms",
      element: (
        <Page title="이용약관">
          <TermsOfService />
        </Page>
      ),
    },
    { path: "*", element: <DirectVisit /> },
  ],
  { basename: routerBasename() },
);
