/**
 * 배너·팝업을 눌렀을 때 가는 곳 (ADR 0059). 다른 사이트면 새 탭으로 열고 어디로 가는지 도메인을 보인다
 * @returns 다른 사이트의 도메인. 이 사이트 안이면 없음
 */
export function outsideHost(link: string): string | undefined {
  return /^https:\/\/([^/?#]+)/.exec(link)?.[1];
}
