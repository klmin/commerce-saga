import { Button } from "@commerce/ui/button";
import type { ComponentType } from "react";

import { providerName } from "@/lib/social-providers";

/** 버튼을 그릴 줄 아는 회사. 서버가 켠 회사(csrf 의 socialProviders) 중 여기 있는 것만 보인다. 색은 회사의 버튼 지침 */
const BRANDS: Record<string, { Logo: ComponentType; className?: string }> = {
  google: { Logo: GoogleLogo },
  kakao: {
    Logo: KakaoLogo,
    className:
      "border-transparent bg-[#FEE500] text-black/85 hover:bg-[#FEE500]/90 hover:text-black/85 dark:bg-[#FEE500] dark:hover:bg-[#FEE500]/90",
  },
  naver: {
    Logo: NaverLogo,
    className:
      "border-transparent bg-[#03C75A] text-white hover:bg-[#03C75A]/90 hover:text-white dark:bg-[#03C75A] dark:hover:bg-[#03C75A]/90",
  },
};

/** 소셜 로그인으로 가는 링크. 주소는 `<base href>` 기준 상대 경로이고 auth-service 가 회사 로그인 화면으로 보낸다 (ADR 0044) */
export function SocialButtons({ providers }: { providers: string[] }) {
  const known = providers.flatMap((id) => {
    const brand = BRANDS[id];
    return brand ? [{ id, ...brand }] : [];
  });
  if (known.length === 0) {
    return null;
  }
  return (
    <div className="flex flex-col gap-3">
      <div className="flex items-center gap-3 text-xs text-muted-foreground">
        <span aria-hidden="true" className="h-px flex-1 bg-border" />
        또는
        <span aria-hidden="true" className="h-px flex-1 bg-border" />
      </div>
      {known.map(({ id, Logo, className }) => (
        <Button key={id} variant="outline" className={className} asChild>
          <a href={`social/authorization/${id}`}>
            <Logo />
            {providerName(id)}로 계속하기
          </a>
        </Button>
      ))}
    </div>
  );
}

function GoogleLogo() {
  return (
    <svg aria-hidden="true" viewBox="0 0 48 48" className="size-4">
      <path
        fill="#EA4335"
        d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"
      />
      <path
        fill="#4285F4"
        d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"
      />
      <path
        fill="#FBBC05"
        d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"
      />
      <path
        fill="#34A853"
        d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
      />
    </svg>
  );
}

function KakaoLogo() {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" className="size-4">
      <path
        fill="#000"
        d="M12 3C6.48 3 2 6.54 2 10.9c0 2.82 1.87 5.29 4.68 6.69l-.95 3.5c-.08.31.27.56.54.38l4.17-2.77c.51.05 1.03.08 1.56.08 5.52 0 10-3.54 10-7.88S17.52 3 12 3z"
      />
    </svg>
  );
}

function NaverLogo() {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24" className="size-3.5">
      <path fill="#fff" d="M16.27 12.85 7.38 0H0v24h7.73V11.16L16.62 24H24V0h-7.73z" />
    </svg>
  );
}
