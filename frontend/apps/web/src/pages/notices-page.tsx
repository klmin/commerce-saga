import { LoadError, Page } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useLocation } from "react-router";

import { type NoticePost, usePosts } from "@/api/posts";

function NoticeRow({ notice, open }: { notice: NoticePost; open: boolean }) {
  return (
    <li>
      <details open={open} className="group">
        <summary className="flex cursor-pointer list-none items-center justify-between gap-4 px-5 py-4 [&::-webkit-details-marker]:hidden">
          <span className="flex min-w-0 flex-col gap-1">
            <span className="font-medium break-words">{notice.title}</span>
            <span className="text-xs text-muted-foreground">
              {new Date(notice.startsAt).toLocaleDateString("ko-KR", {
                timeZone: "Asia/Seoul",
                dateStyle: "long",
              })}
            </span>
          </span>
          <span
            aria-hidden
            className="text-muted-foreground transition-transform group-open:rotate-180 motion-reduce:transition-none"
          >
            ▾
          </span>
        </summary>
        <p className="border-t bg-muted/40 px-5 py-4 text-sm break-words whitespace-pre-line">
          {notice.description || "내용이 없습니다."}
        </p>
      </details>
    </li>
  );
}

function NoticeList() {
  const posts = usePosts();
  const { hash } = useLocation();
  if (posts.isPending) {
    return <ListSkeleton rows={3} />;
  }
  if (posts.isError) {
    return <LoadError error={posts.error} retry={() => posts.refetch()} />;
  }
  const notices = posts.data.filter((post) => post.placement === "NOTICE");
  if (notices.length === 0) {
    return <p className="text-sm text-muted-foreground">올라온 공지가 없습니다.</p>;
  }
  return (
    <ul
      aria-label="공지"
      className="flex flex-col divide-y overflow-hidden rounded-xl border bg-card"
    >
      {notices.map((notice) => (
        <NoticeRow key={notice.id} notice={notice} open={hash === `#${notice.id}`} />
      ))}
    </ul>
  );
}

/** 공지사항 (ADR 0059): 로그인하지 않아도 본다. 홈에서 누르고 온 공지는 펼쳐져 있다 */
export function NoticesPage() {
  return (
    <Page title="공지사항">
      <h1 className="text-2xl font-bold">공지사항</h1>
      <NoticeList />
    </Page>
  );
}
