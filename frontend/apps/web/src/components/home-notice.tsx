import { Link } from "react-router";

import { usePosts } from "@/api/posts";

/** 홈 맨 위의 공지 한 줄 (ADR 0059). 가장 앞의 공지만 보이고, 누르면 공지사항에서 펼쳐진다 */
export function HomeNotice() {
  const notice = usePosts().data?.find((post) => post.placement === "NOTICE");
  if (!notice) {
    return null;
  }
  return (
    <Link
      to={`/notices#${notice.id}`}
      className="flex items-center gap-3 rounded-lg border bg-card px-4 py-2.5 text-sm hover:bg-accent"
    >
      <span className="shrink-0 font-semibold text-primary">공지</span>{" "}
      <span className="truncate">{notice.title}</span>
    </Link>
  );
}
