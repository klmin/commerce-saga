import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { type ComponentProps, type ReactNode, useState } from "react";

type FieldProps = {
  id: string;
  label: string;
  /** 입력 규칙. 오류가 있으면 오류를 대신 보인다 */
  hint?: string;
  /** 서버가 거절한 이유 */
  error?: string | null;
  /** 라벨 줄 오른쪽 (비밀번호 찾기 링크) */
  aside?: ReactNode;
  /** 입력칸 오른쪽에 붙는 버튼 */
  action?: ReactNode;
  /** 입력칸 안 오른쪽에 겹치는 아이콘 버튼 */
  inset?: ReactNode;
} & ComponentProps<"input">;

/** 라벨 + 입력 + 규칙·오류. 오류는 그 칸 바로 아래에 보이고, 읽기 도구에도 칸과 이어 알린다 */
export function Field({ id, label, hint, error, aside, action, inset, ...props }: FieldProps) {
  const note = error ?? hint;
  const noteId = `${id}-note`;
  return (
    <div className="flex flex-col gap-2">
      <div className="flex items-center justify-between">
        <Label htmlFor={id}>{label}</Label>
        {aside}
      </div>
      <div className="flex gap-2">
        <div className="relative flex-1">
          <Input
            id={id}
            required
            aria-invalid={error ? true : undefined}
            aria-describedby={note ? noteId : undefined}
            {...props}
          />
          {inset}
        </div>
        {action}
      </div>
      {note && (
        <p
          id={noteId}
          role={error ? "alert" : undefined}
          className={error ? "text-sm text-destructive" : "text-xs text-muted-foreground"}
        >
          {note}
        </p>
      )}
    </div>
  );
}

/** 입력한 값을 볼 수 있는 비밀번호 칸. 한 번 더 입력하는 칸 대신 쓴다 */
export function PasswordField(props: Omit<FieldProps, "type" | "action" | "inset">) {
  const [visible, setVisible] = useState(false);
  return (
    <Field
      {...props}
      type={visible ? "text" : "password"}
      autoCapitalize="none"
      spellCheck={false}
      // Edge 는 비밀번호 칸에 보기 버튼을 따로 그린다
      className="pr-10 [&::-ms-reveal]:hidden"
      inset={
        <button
          type="button"
          className="absolute inset-y-0 right-0 flex w-10 items-center justify-center rounded-md text-muted-foreground outline-none hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring/50"
          aria-label={visible ? `${props.label} 숨기기` : `${props.label} 보기`}
          onClick={() => setVisible((v) => !v)}
        >
          <EyeIcon crossed={visible} />
        </button>
      }
    />
  );
}

/** 누르면 될 상태를 그린다: 가려져 있으면 눈, 보이면 빗금 친 눈 */
function EyeIcon({ crossed }: { crossed: boolean }) {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      className="size-4"
      fill="none"
      stroke="currentColor"
      strokeWidth={2}
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d="M2 12c2-4.5 5.7-7 10-7s8 2.5 10 7c-2 4.5-5.7 7-10 7S4 16.5 2 12z" />
      <circle cx="12" cy="12" r="3" />
      {crossed && <path d="M4 4l16 16" />}
    </svg>
  );
}

/** 가입과 재설정이 같이 쓰는 새 비밀번호 칸 (규칙의 원본은 auth-service 의 PasswordPolicy) */
export function NewPasswordField(props: Pick<FieldProps, "id" | "name" | "label" | "error">) {
  return (
    <PasswordField
      {...props}
      hint="8~64자"
      autoComplete="new-password"
      minLength={8}
      maxLength={64}
    />
  );
}
