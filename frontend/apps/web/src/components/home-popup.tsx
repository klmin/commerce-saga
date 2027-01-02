import { Button } from "@commerce/ui/button";
import { Dialog } from "@commerce/ui/dialog";
import { useState } from "react";
import { Link } from "react-router";

import { usePosts } from "@/api/posts";
import { hiddenPopups, hidePopup } from "@/lib/hidden-popups";
import { outsideHost } from "@/lib/post-link";

/** 홈 팝업 (ADR 0059). 여럿이면 하나를 닫을 때 다음 것이 뜬다. 못 읽으면 뜨지 않는다 */
export function HomePopup() {
  const posts = usePosts();
  const [hidden, setHidden] = useState(hiddenPopups);
  const popup = posts.data
    ?.filter((post) => post.placement === "POPUP")
    .find((post) => !hidden.includes(post.id));
  if (!popup) {
    return null;
  }
  const host = popup.linkPath ? outsideHost(popup.linkPath) : undefined;
  const hide = (until: "visit" | "today") => {
    hidePopup(popup.id, until);
    setHidden([...hidden, popup.id]);
  };
  return (
    <Dialog
      key={popup.id}
      title={popup.title}
      description={popup.description}
      onClose={() => hide("visit")}
    >
      {popup.linkPath && (
        <Button asChild className="mt-2">
          <Link to={popup.linkPath} target={host && "_blank"} onClick={() => hide("visit")}>
            자세히 보기
            {host && (
              <span className="min-w-0 truncate text-xs font-normal">
                {host} <span aria-hidden>↗</span>
                <span className="sr-only">새 창</span>
              </span>
            )}
          </Link>
        </Button>
      )}
      <div className="flex justify-between border-t pt-3">
        <Button type="button" variant="ghost" size="sm" onClick={() => hide("today")}>
          오늘 하루 보지 않기
        </Button>
        <Button type="button" variant="ghost" size="sm" onClick={() => hide("visit")}>
          닫기
        </Button>
      </div>
    </Dialog>
  );
}
