import { Button } from "@commerce/ui/button";
import { useEffect, useRef, useState } from "react";

import type { SendCodeResult } from "@/lib/email-code";

import { Field } from "./fields";

/** 이메일 + "코드 받기" + 6자리 코드 (ADR 0044). 코드 확인은 폼을 보낼 때 서버가 한다 */
export function EmailCodeFields({
  sendCode,
  defaultEmail,
  emailError,
  codeError,
  onSent,
  autoFocus,
}: {
  sendCode: (email: string) => Promise<SendCodeResult>;
  defaultEmail?: string;
  emailError?: string | null;
  codeError?: string | null;
  /** 코드를 새로 보냈다: 앞 코드의 오류를 지운다 */
  onSent?: () => void;
  autoFocus?: boolean;
}) {
  const email = useRef<HTMLInputElement>(null);
  const [sending, setSending] = useState(false);
  const [result, setResult] = useState<SendCodeResult | null>(null);
  const [wait, startWait] = useCountdown();

  async function send() {
    // 브라우저의 이메일 형식 검사와 안내를 그대로 쓴다
    if (!email.current?.reportValidity()) {
      return;
    }
    setSending(true);
    const next = await sendCode(email.current.value);
    setSending(false);
    setResult(next);
    startWait(next.retryAfter);
    if (next.sent) {
      onSent?.();
    }
  }

  const label = result ? "다시 보내기" : "코드 받기";
  return (
    <>
      <Field
        id="email"
        name="email"
        label="이메일"
        ref={email}
        type="email"
        maxLength={254}
        autoComplete="email"
        autoFocus={autoFocus}
        defaultValue={defaultEmail}
        error={emailError}
        onChange={() => {
          // 기다리는 시간은 이메일마다다. 잘못 넣은 주소를 고치면 바로 받을 수 있게
          setResult(null);
          startWait(0);
        }}
      />
      <div className="flex flex-col gap-2">
        <Field
          id="emailCode"
          name="emailCode"
          label="인증 코드"
          inputMode="numeric"
          autoComplete="one-time-code"
          pattern="[0-9]{6}"
          maxLength={6}
          placeholder="숫자 6자리"
          title="메일로 받은 숫자 6자리"
          error={codeError}
          action={
            <Button
              type="button"
              variant="outline"
              className="shrink-0"
              disabled={sending || wait > 0}
              onClick={() => void send()}
            >
              {sending ? "보내는 중" : wait > 0 ? `${label} (${wait}초)` : label}
            </Button>
          }
        />
        {result && !(result.sent && codeError) && (
          <p
            role={result.sent ? "status" : "alert"}
            className={result.sent ? "text-sm text-muted-foreground" : "text-sm text-destructive"}
          >
            {result.sent
              ? "코드를 보냈습니다. 10분 안에 입력해 주세요. 안 보이면 스팸함도 확인해 주세요."
              : result.message}
          </p>
        )}
      </div>
    </>
  );
}

/** 남은 초. 0 이 되면 멈춘다 */
function useCountdown(): [number, (seconds: number) => void] {
  const [left, setLeft] = useState(0);
  const running = left > 0;
  useEffect(() => {
    if (!running) {
      return;
    }
    const timer = setInterval(() => setLeft((n) => Math.max(n - 1, 0)), 1_000);
    return () => clearInterval(timer);
  }, [running]);
  return [left, setLeft];
}
