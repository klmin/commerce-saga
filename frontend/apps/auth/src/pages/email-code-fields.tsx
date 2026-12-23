import { Button } from "@commerce/ui/button";
import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { useEffect, useRef, useState } from "react";

import type { CsrfToken } from "@/lib/csrf";
import { sendSignUpCode, type SendCodeResult } from "@/lib/email-code";

import { Field } from "./auth-form";

/** 이메일 + "코드 받기" + 6자리 코드 (ADR 0044). 코드 확인은 가입할 때 서버가 한다 */
export function EmailCodeFields({ csrf, defaultEmail }: { csrf: CsrfToken; defaultEmail: string }) {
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
    const next = await sendSignUpCode(csrf, email.current.value);
    setSending(false);
    setResult(next);
    startWait(next.retryAfter);
  }

  const label = result ? "다시 보내기" : "코드 받기";
  return (
    <>
      <div className="flex flex-col gap-2">
        <Label htmlFor="email">이메일</Label>
        <div className="flex gap-2">
          <Input
            id="email"
            name="email"
            ref={email}
            type="email"
            required
            maxLength={254}
            autoComplete="email"
            defaultValue={defaultEmail}
            onChange={() => {
              // 기다리는 시간은 이메일마다다. 잘못 넣은 주소를 고치면 바로 받을 수 있게
              setResult(null);
              startWait(0);
            }}
          />
          <Button
            type="button"
            variant="outline"
            className="shrink-0"
            aria-label={wait > 0 ? `${label} (${wait}초)` : undefined}
            disabled={sending || wait > 0}
            onClick={() => void send()}
          >
            {sending ? "보내는 중" : wait > 0 ? `${wait}초 후` : label}
          </Button>
        </div>
        {result && (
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
      <Field
        id="emailCode"
        name="emailCode"
        label="인증 코드"
        inputMode="numeric"
        autoComplete="one-time-code"
        pattern="[0-9]{6}"
        maxLength={6}
        title="메일로 받은 숫자 6자리"
      />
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
