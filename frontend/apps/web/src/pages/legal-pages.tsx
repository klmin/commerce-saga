import { Brand } from "@commerce/ui/brand";
import { Page } from "@commerce/ui/page";
import { Link, Outlet } from "react-router";

import { PrivacyPolicy, TermsOfService } from "@/components/legal-documents";
import { LegalLinks } from "@/components/legal-links";

/** 로그인하지 않아도 보는 화면의 틀. 지금 사용자를 확인하지 않는다(확인하면 로그인으로 넘어간다) */
export function PublicLayout() {
  return (
    <div className="flex min-h-svh flex-col">
      <header className="border-b">
        <div className="mx-auto w-full max-w-3xl px-4 py-4">
          <Link to="/">
            <Brand />
          </Link>
        </div>
      </header>
      <div className="flex-1">
        <Outlet />
      </div>
      <footer className="border-t">
        <div className="mx-auto w-full max-w-3xl px-4 py-6 text-xs text-muted-foreground">
          <LegalLinks />
        </div>
      </footer>
    </div>
  );
}

export function PrivacyPage() {
  return (
    <Page title="개인정보 처리방침">
      <PrivacyPolicy />
    </Page>
  );
}

export function TermsPage() {
  return (
    <Page title="이용약관">
      <TermsOfService />
    </Page>
  );
}
