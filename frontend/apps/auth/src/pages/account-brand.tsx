import { Brand } from "@commerce/ui/brand";

/** 인증 화면의 로고. klmin.dev 서비스들이 함께 쓰는 로그인이라 특정 서비스 이름을 넣지 않는다 (ADR 0070) */
export function AccountBrand({ onDark = false }: { onDark?: boolean }) {
  return (
    <Brand
      name="klmin.dev"
      label="계정"
      labelClassName={onDark ? "bg-white/15 text-white" : "bg-primary/10 text-primary"}
      markClassName={onDark ? "bg-white text-violet-700" : undefined}
    />
  );
}
