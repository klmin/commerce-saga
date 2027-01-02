import { ApiError } from "@commerce/bff/api";
import { showError } from "@commerce/ui/error-alert";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { useLocation } from "react-router";

import {
  type Notification,
  readAllNotifications,
  readNotification,
  unreadNotificationCount,
} from "@/api/history";
import { productNames } from "@/api/products";
import { isUnread } from "@/lib/history/labels";

/** 알림 목록·개수 캐시의 앞부분. 읽음이 바뀌면 한꺼번에 다시 읽는다 */
export const NOTIFICATIONS = ["notifications"] as const;

const REFRESH_MS = 60_000;

/** 안 읽은 개수 (ADR 0026 7절). 화면을 옮길 때, 창으로 돌아올 때, 보고 있는 동안 1분마다 다시 읽는다 */
export function useUnreadNotificationCount() {
  const { pathname } = useLocation();
  const { data = 0, refetch } = useQuery({
    queryKey: [...NOTIFICATIONS, "unread-count"],
    queryFn: unreadNotificationCount,
    refetchInterval: REFRESH_MS,
    refetchOnWindowFocus: true,
  });
  // 이미 읽는 중이면(처음 그릴 때 등) 다시 부르지 않는다
  useEffect(() => void refetch({ cancelRefetch: false }), [pathname, refetch]);
  return { count: data, refetch };
}

export function useReadNotifications() {
  const queryClient = useQueryClient();
  const refresh = () => queryClient.invalidateQueries({ queryKey: NOTIFICATIONS });
  // 실패해도 안 읽음으로 남을 뿐이라 알리지 않는다. 사용자는 이미 주문·상품 화면으로 가고 있다
  const one = useMutation({ mutationFn: readNotification, onSettled: refresh });
  const all = useMutation({
    mutationFn: readAllNotifications,
    onError: (e) => showError(e instanceof ApiError ? e.message : "잠시 뒤 다시 시도해 주세요."),
    onSettled: refresh,
  });
  return {
    read: (n: Notification) => {
      if (isUnread(n)) {
        one.mutate(n.id);
      }
    },
    readAll: all.mutate,
    readingAll: all.isPending,
  };
}

/** 재입고 알림의 상품 이름 (notification 은 상품 이름을 모른다, ADR 0026) */
export function useNotificationProductNames(notifications: readonly Notification[] = []) {
  const ids = [...new Set(notifications.flatMap((n) => n.productId ?? []))];
  return useQuery({
    queryKey: ["product-names", ids],
    queryFn: () => productNames(ids),
    enabled: ids.length > 0,
  });
}
