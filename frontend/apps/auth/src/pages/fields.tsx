import { Button } from "@commerce/ui/button";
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
} & ComponentProps<"input">;

/** 라벨 + 입력 + 규칙·오류. 오류는 그 칸 바로 아래에 보이고, 읽기 도구에도 칸과 이어 알린다 */
export function Field({ id, label, hint, error, aside, action, ...props }: FieldProps) {
  const note = error ?? hint;
  const noteId = `${id}-note`;
  return (
    <div className="flex flex-col gap-2">
      <div className="flex items-center justify-between">
        <Label htmlFor={id}>{label}</Label>
        {aside}
      </div>
      <div className="flex gap-2">
        <Input
          id={id}
          required
          aria-invalid={error ? true : undefined}
          aria-describedby={note ? noteId : undefined}
          {...props}
        />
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
export function PasswordField(props: Omit<FieldProps, "type" | "action">) {
  const [visible, setVisible] = useState(false);
  return (
    <Field
      {...props}
      type={visible ? "text" : "password"}
      autoCapitalize="none"
      spellCheck={false}
      action={
        <Button
          type="button"
          variant="outline"
          className="shrink-0"
          aria-label={visible ? `${props.label} 숨기기` : `${props.label} 보기`}
          onClick={() => setVisible((v) => !v)}
        >
          {visible ? "숨기기" : "보기"}
        </Button>
      }
    />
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
