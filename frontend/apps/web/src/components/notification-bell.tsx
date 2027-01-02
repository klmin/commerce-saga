import { Button } from "@commerce/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@commerce/ui/dropdown-menu";
import { useQuery } from "@tanstack/react-query";
import { cn } from "cn";
import { Link } from "react-router";

import { myNotifications, type Notification } from "@/api/history";
import { UnreadDot } from "@/components/unread-dot";
import {
  NOTIFICATIONS,
  useNotificationProductNames,
  useReadNotifications,
  useUnreadNotificationCount,
} from "@/hooks/use-notifications";
import { isUnread, notificationLink, unreadBadge } from "@/lib/history/labels";
import { formatTime } from "@/lib/orders/format";
import { productName } from "@/lib/products";

const RECENT_SIZE = 7;

/** 헤더의 알림 종: 안 읽은 개수와 최근 알림 (ADR 0026 7절). 열기만 해서는 읽음이 되지 않고, 알림을 누르면 읽음이 된다 */
export function NotificationBell() {
  const unread = useUnreadNotificationCount();
  return (
    <DropdownMenu onOpenChange={(open) => open && void unread.refetch()}>
      <DropdownMenuTrigger asChild>
        <Button
          variant="ghost"
          size="icon-sm"
          className="relative"
          aria-label={unread.count > 0 ? `알림 (안 읽음 ${unreadBadge(unread.count)}개)` : "알림"}
        >
          <svg
            aria-hidden
            viewBox="0 0 24 24"
            className="size-5"
            fill="none"
            stroke="currentColor"
            strokeWidth={2}
            strokeLinecap="round"
            strokeLinejoin="round"
          >
            <path d="M6 9a6 6 0 0 1 12 0c0 6 2.5 7.5 2.5 7.5h-17S6 15 6 9Z" />
            <path d="M10 20.5a2.2 2.2 0 0 0 4 0" />
          </svg>
          {unread.count > 0 && (
            <span
              aria-hidden="true"
              className="absolute -top-1 left-4 rounded-full bg-primary px-1.5 text-[0.6875rem] leading-4 font-semibold text-primary-foreground"
            >
              {unreadBadge(unread.count)}
            </span>
          )}
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent
        align="end"
        collisionPadding={8}
        className="flex max-h-(--radix-dropdown-menu-content-available-height) w-80 max-w-[calc(100vw-1rem)] flex-col"
      >
        <RecentNotifications unreadCount={unread.count} />
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

/** 열 때마다 새로 읽는다 (목록은 열려 있을 때만 그려진다) */
function RecentNotifications({ unreadCount }: { unreadCount: number }) {
  const recent = useQuery({
    queryKey: [...NOTIFICATIONS, "recent"],
    queryFn: () => myNotifications(undefined, RECENT_SIZE),
  });
  const names = useNotificationProductNames(recent.data);
  const { read, readAll, readingAll } = useReadNotifications();
  const newest = recent.data?.[0];
  return (
    <>
      <DropdownMenuLabel>최근 알림</DropdownMenuLabel>
      <div className="min-h-0 overflow-y-auto">
        {recent.data?.map((n) => (
          <RecentItem
            key={n.id}
            n={n}
            productTitle={n.productId ? productName(n.productId, names.data) : undefined}
            onRead={() => read(n)}
          />
        ))}
        {!newest && (
          <p role="status" className="px-2 py-6 text-center text-sm text-muted-foreground">
            {recent.isPending
              ? "불러오는 중입니다."
              : recent.isError
                ? "알림을 불러오지 못했습니다."
                : "아직 알림이 없습니다."}
          </p>
        )}
      </div>
      <DropdownMenuSeparator />
      <div className="flex justify-between">
        <DropdownMenuItem
          disabled={!newest || unreadCount === 0 || readingAll}
          onSelect={(e) => {
            // 읽음으로 바뀐 것이 보이게 목록을 열어 둔다
            e.preventDefault();
            if (newest) {
              readAll(newest.id);
            }
          }}
        >
          모두 읽음
        </DropdownMenuItem>
        <DropdownMenuItem asChild>
          <Link to="/notifications">전체 보기</Link>
        </DropdownMenuItem>
      </div>
    </>
  );
}

function RecentItem({
  n,
  productTitle,
  onRead,
}: {
  n: Notification;
  productTitle?: string;
  onRead: () => void;
}) {
  const unread = isUnread(n);
  const className = "flex-col items-start gap-0.5";
  const body = (
    <>
      {productTitle && <span className="font-medium">{productTitle}</span>}
      <span className={cn("line-clamp-2", unread ? "font-semibold" : "text-muted-foreground")}>
        {unread && <UnreadDot />}
        {n.message}
      </span>
      <span className="text-xs text-muted-foreground">{formatTime(n.createdAt)}</span>
    </>
  );
  const to = notificationLink(n);
  return (
    <DropdownMenuItem asChild={Boolean(to)} className={className} onSelect={onRead}>
      {to ? <Link to={to}>{body}</Link> : body}
    </DropdownMenuItem>
  );
}
