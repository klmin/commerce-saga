import { Dialog } from "radix-ui";
import type { ReactNode } from "react";

/** 좁은 화면에서 아래에서 올라오는 창. trigger 를 누르면 열리고, 바깥·Esc 로 닫는다. close 는 맨 아래 닫는 버튼 */
export function Sheet({
  title,
  trigger,
  close,
  children,
}: {
  title: string;
  trigger: ReactNode;
  close: ReactNode;
  children: ReactNode;
}) {
  return (
    <Dialog.Root>
      <Dialog.Trigger asChild>{trigger}</Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-50 animate-in bg-black/50 fade-in-0" />
        <Dialog.Content
          aria-describedby={undefined}
          className="fixed inset-x-0 bottom-0 z-50 flex max-h-[85vh] animate-in flex-col gap-4 overflow-y-auto rounded-t-xl border-t bg-background p-6 shadow-lg slide-in-from-bottom"
        >
          <Dialog.Title className="font-semibold">{title}</Dialog.Title>
          {children}
          <Dialog.Close asChild>{close}</Dialog.Close>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
