const NAMES: Record<string, string> = {
  google: "Google",
  kakao: "카카오",
  naver: "네이버",
};

/** 화면에 보이는 회사 이름. id 는 auth-service 의 SocialProvider.id() */
export function providerName(id: string): string {
  return NAMES[id] ?? "소셜";
}
