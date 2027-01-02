/** 안 읽은 알림 앞의 점. 화면 낭독기에는 "안 읽음"으로 읽힌다 */
export function UnreadDot() {
  return (
    <>
      <span
        aria-hidden="true"
        className="mr-1.5 inline-block size-2 rounded-full bg-primary align-middle"
      />
      <span className="sr-only">안 읽음 </span>
    </>
  );
}
