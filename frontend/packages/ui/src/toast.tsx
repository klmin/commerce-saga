import { Toast } from "radix-ui";
import { type ReactNode, useSyncExternalStore } from "react";

type ToastMessage = { id: number; message: string; action?: ReactNode };

let current: ToastMessage | null = null;
let lastId = 0;
const listeners = new Set<() => void>();

function set(next: ToastMessage | null) {
  current = next;
  listeners.forEach((notify) => notify());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => void listeners.delete(listener);
}

/**
 * 누른 동작이 끝났다고 화면 아래에 잠깐 알린다. 하던 일을 막지 않고, 새 알림이 오면 앞의 것을 바꾼다.
 * action 은 이어서 갈 곳(링크). 실패는 확인해야 하므로 showError 를 쓴다
 */
export function showToast(message: string, action?: ReactNode) {
  set({ id: ++lastId, message, action });
}

export function closeToast() {
  set(null);
}

/** showToast 가 띄우는 알림. 앱마다 틀에 하나. 마우스를 올리거나 초점이 있으면 사라지지 않는다 */
export function ToastHost() {
  const toast = useSyncExternalStore(subscribe, () => current);
  return (
    <Toast.Provider label="알림" duration={6_000} swipeDirection="down">
      {toast && (
        <Toast.Root
          key={toast.id}
          onOpenChange={(open) => !open && closeToast()}
          className="flex animate-in items-center gap-4 rounded-lg bg-foreground px-4 py-3 text-sm text-background shadow-lg fade-in-0 slide-in-from-bottom-4"
        >
          <Toast.Description className="min-w-0 flex-1 break-keep">
            {toast.message}
          </Toast.Description>
          {toast.action && (
            // 누르면 옮겨 가고 알림은 닫는다
            <span
              className="shrink-0 font-semibold underline underline-offset-4"
              onClick={closeToast}
            >
              {toast.action}
            </span>
          )}
          <Toast.Close aria-label="알림 닫기" className="shrink-0 cursor-pointer px-1">
            ✕
          </Toast.Close>
        </Toast.Root>
      )}
      <Toast.Viewport
        label="알림 ({hotkey})"
        className="fixed bottom-6 left-1/2 z-50 w-[calc(100%-2rem)] max-w-md -translate-x-1/2 outline-none"
      />
    </Toast.Provider>
  );
}
