/**
 * 화면 SPA 공통 로고 (사용자·관리자·인증 화면이 같은 모양, 후속 9-6). name 은 이름(첫 글자가 사각형 안에), label 은 로고 옆 배지(예: 관리자).
 * 인증 화면만 이름이 다르다: 쇼핑몰이 아니라 klmin.dev 서비스들이 함께 쓰는 로그인이다 (ADR 0070)
 * 로고 사각형은 앱의 --primary 를 따라 화면마다 색이 다르다(사용자 남색·관리자 주황·인증 보라).
 * labelClassName·markClassName 으로 배지·사각형 색을 바꾼다(어두운 배경 등). 링크는 부르는 쪽이 감싼다(인증 화면은 링크 없이)
 */
export function Brand({
  name = "Orderly",
  label,
  labelClassName,
  markClassName = "bg-primary text-primary-foreground",
}: {
  name?: string;
  label?: string;
  labelClassName?: string;
  markClassName?: string;
}) {
  return (
    <span className="flex items-center gap-2 text-lg font-bold tracking-tight">
      <span
        aria-hidden="true"
        className={`flex size-7 items-center justify-center rounded-md text-sm ${markClassName}`}
      >
        {name.charAt(0).toUpperCase()}
      </span>
      {name}
      {label && (
        <span
          className={`rounded-full px-2 py-0.5 text-xs font-medium ${labelClassName ?? "bg-secondary text-secondary-foreground"}`}
        >
          {label}
        </span>
      )}
    </span>
  );
}
