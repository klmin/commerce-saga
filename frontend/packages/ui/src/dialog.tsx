import { Dialog as DialogPrimitive } from "radix-ui";
import type { ReactNode } from "react";

/** 화면 가운데 창. 그리면 열려 있고, 바깥·Esc 로 닫으면 onClose. 실패 알림은 showError 를 쓴다 */
export function Dialog({
  title,
  description,
  onClose,
  children,
}: {
  title: string;
  description?: string;
  onClose: () => void;
  children: ReactNode;
}) {
  return (
    <DialogPrimitive.Root open onOpenChange={(open) => !open && onClose()}>
      <DialogPrimitive.Portal>
        <DialogPrimitive.Overlay className="fixed inset-0 z-50 animate-in bg-black/50 fade-in-0" />
        <DialogPrimitive.Content
          {...(description ? {} : { "aria-describedby": undefined })}
          // 첫 버튼이 아니라 창에 초점을 둔다. 엔터를 잘못 눌러 버튼이 눌리지 않게
          onOpenAutoFocus={(event) => {
            event.preventDefault();
            (event.currentTarget as HTMLElement).focus();
          }}
          className="fixed top-1/2 left-1/2 z-50 flex max-h-[85vh] w-[calc(100%-2rem)] max-w-sm -translate-x-1/2 -translate-y-1/2 animate-in flex-col gap-3 overflow-y-auto rounded-xl border bg-background p-6 shadow-lg fade-in-0 outline-none zoom-in-95"
        >
          <DialogPrimitive.Title className="text-lg font-bold break-words">
            {title}
          </DialogPrimitive.Title>
          {description && (
            <DialogPrimitive.Description className="text-sm break-words whitespace-pre-line">
              {description}
            </DialogPrimitive.Description>
          )}
          {children}
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  );
}
