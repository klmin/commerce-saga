import type { ReactNode } from "react";

/**
 * 처리방침·약관의 틀. 본문은 앱마다 따로 둔다: 계정(가입·로그인)은 인증 화면, 주문·리뷰는 사용자 화면 (ADR 0070)
 */
const CONTACT = "help@klmin.dev";

export function ContactLink() {
  return (
    <a href={`mailto:${CONTACT}`} className="text-foreground underline underline-offset-4">
      {CONTACT}
    </a>
  );
}

export function LegalDocument({
  title,
  effectiveDate,
  children,
}: {
  title: string;
  effectiveDate: string;
  children: ReactNode;
}) {
  return (
    <article className="flex flex-col gap-8 text-sm leading-relaxed text-muted-foreground">
      <header className="flex flex-col gap-1">
        <h1 className="text-2xl font-semibold text-foreground">{title}</h1>
        <p>시행일: {effectiveDate}</p>
      </header>
      {children}
    </article>
  );
}

export function LegalSection({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-3">
      <h2 className="text-base font-semibold text-foreground">{title}</h2>
      {children}
    </section>
  );
}

/** 좁은 화면에서는 표만 옆으로 민다 */
export function LegalTable({ head, rows }: { head: string[]; rows: string[][] }) {
  return (
    <div className="overflow-x-auto rounded-md border">
      <table className="w-full min-w-xl text-left">
        <thead className="bg-muted/50 text-foreground">
          <tr>
            {head.map((name) => (
              <th key={name} scope="col" className="px-3 py-2 font-medium">
                {name}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row[0]} className="border-t align-top">
              {row.map((cell, i) => (
                <td key={head[i]} className="px-3 py-2">
                  {cell}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
