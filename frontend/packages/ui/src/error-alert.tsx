import { AlertDialog } from "radix-ui";
import { useSyncExternalStore } from "react";

import { Button } from "./button";

type ErrorAlert = { title: string; message: string };

let current: ErrorAlert | null = null;
const listeners = new Set<() => void>();

function set(next: ErrorAlert | null) {
  current = next;
  listeners.forEach((notify) => notify());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => void listeners.delete(listener);
}

/**
 * 누른 동작이 실패했을 때 알림 창을 띄운다. 창은 앱 틀의 ErrorAlertHost 가 그리므로 부른 컴포넌트가 사라져도 남는다
 * (예: 결제가 거절돼 주문을 다시 읽으면 결제 칸이 없어진다).
 * 화면을 못 불러온 것은 LoadError(그 자리에서 다시 시도), 입력값 안내는 입력 칸 옆에 둔다
 */
export function showError(message: string, title = "처리하지 못했습니다") {
  set({ title, message });
}

export function closeError() {
  set(null);
}

/** showError 가 띄우는 창. 앱마다 틀에 하나 */
export function ErrorAlertHost() {
  const error = useSyncExternalStore(subscribe, () => current);
  if (!error) {
    return null;
  }
  return (
    <AlertDialog.Root open onOpenChange={(open) => !open && closeError()}>
      <AlertDialog.Portal>
        <AlertDialog.Overlay className="fixed inset-0 z-50 animate-in bg-black/50 fade-in-0" />
        <AlertDialog.Content className="fixed top-1/2 left-1/2 z-50 flex w-[calc(100%-2rem)] max-w-sm -translate-x-1/2 -translate-y-1/2 animate-in flex-col gap-3 rounded-lg border bg-background p-6 shadow-lg fade-in-0 zoom-in-95">
          <AlertDialog.Title className="font-semibold">{error.title}</AlertDialog.Title>
          <AlertDialog.Description className="text-sm break-keep text-muted-foreground">
            {error.message}
          </AlertDialog.Description>
          <AlertDialog.Action asChild>
            <Button size="sm" className="mt-2 self-end">
              확인
            </Button>
          </AlertDialog.Action>
        </AlertDialog.Content>
      </AlertDialog.Portal>
    </AlertDialog.Root>
  );
}
