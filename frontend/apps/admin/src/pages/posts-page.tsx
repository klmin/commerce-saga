import { Button } from "@commerce/ui/button";
import { DatePicker } from "@commerce/ui/date-picker";
import { showError } from "@commerce/ui/error-alert";
import { Input } from "@commerce/ui/input";
import { Label } from "@commerce/ui/label";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { Textarea } from "@commerce/ui/textarea";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useId, useState } from "react";

import { listCoupons } from "@/api/admin";
import { type AdminPost, listPosts, savePost, setPostEnabled } from "@/api/posts";
import { failureMessage, won } from "@/lib/format";
import {
  descriptionMaxLength,
  kstDay,
  lastKstDay,
  parsePostInput,
  type Placement,
  PLACEMENT_LABEL,
  POST_PHASE_LABEL,
  postPhase,
  TITLE_MAX_LENGTH,
  type Tone,
  TONE_LABEL,
} from "@/lib/post-input";

import { ActionForm, type SubmitResult } from "./product-forms";

const WEEK_MS = 7 * 24 * 60 * 60 * 1000;
const SELECT =
  "h-9 w-full max-w-md rounded-md border border-input bg-transparent px-2 text-sm dark:bg-input/30";

const TONE_SWATCH: Record<Tone, string> = {
  BLUE: "bg-blue-700",
  GREEN: "bg-emerald-700",
  DARK: "bg-zinc-800 dark:ring-1 dark:ring-zinc-500",
};

const PHASE_STYLE: Record<ReturnType<typeof postPhase>, string> = {
  showing: "bg-emerald-100 text-emerald-900 dark:bg-emerald-950 dark:text-emerald-200",
  scheduled: "bg-amber-100 text-amber-900 dark:bg-amber-950 dark:text-amber-200",
  off: "bg-muted text-muted-foreground",
  ended: "bg-muted text-muted-foreground",
};

/** "2026-12-27" → "2026년 12월 27일" */
function dayText(day: string): string {
  const [year, month, date] = day.split("-").map(Number);
  return `${year}년 ${month}월 ${date}일`;
}

function useCoupons() {
  return useQuery({ queryKey: ["admin-coupons"], queryFn: listCoupons });
}

function Labeled({
  label,
  hint,
  children,
}: {
  label: string;
  hint?: string;
  children: (id: string) => ReactNode;
}) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1">
      <Label htmlFor={id}>{label}</Label>
      {children(id)}
      {hint && <p className="text-xs text-muted-foreground">{hint}</p>}
    </div>
  );
}

function CouponSelect({ couponId }: { couponId: string | null }) {
  const coupons = useCoupons();
  return (
    <Labeled label="쿠폰" hint="고르면 이벤트에 쿠폰 조건과 받기 버튼이 나옵니다.">
      {(id) =>
        coupons.isError ? (
          <>
            {/* 목록을 못 읽어도 지금 연결된 쿠폰은 저장할 때 그대로 보낸다 */}
            <input type="hidden" name="couponId" value={couponId ?? ""} />
            <LoadError error={coupons.error} retry={() => coupons.refetch()} />
          </>
        ) : (
          // 목록이 온 뒤에 그려야 지금 쿠폰이 골라진다. 그 전에 저장해도 연결은 그대로다
          <select
            key={String(coupons.isPending)}
            id={id}
            name="couponId"
            defaultValue={couponId ?? ""}
            className={SELECT}
          >
            {coupons.isPending ? (
              <option value={couponId ?? ""}>불러오는 중...</option>
            ) : (
              <>
                <option value="">없음</option>
                {/* 목록은 최근 쿠폰만 온다. 연결된 쿠폰이 그보다 오래됐어도 풀리지 않게 */}
                {couponId && !coupons.data.some((c) => c.id === couponId) && (
                  <option value={couponId}>지금 연결된 쿠폰</option>
                )}
                {coupons.data.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name} ({won(c.discountAmount)} 할인)
                  </option>
                ))}
              </>
            )}
          </select>
        )
      }
    </Labeled>
  );
}

/** 라디오 버튼 몇 개 중 하나. 고른 것은 테두리와 배경으로 보인다 */
function Choices<T extends string>({
  legend,
  name,
  options,
  value,
  onChange,
  swatch,
}: {
  legend: string;
  name: string;
  options: Record<T, string>;
  value: T;
  onChange: (value: T) => void;
  swatch?: Record<T, string>;
}) {
  return (
    <fieldset className="flex flex-col gap-1">
      <legend className="mb-1 text-sm font-medium">{legend}</legend>
      <div className="flex flex-wrap gap-2">
        {(Object.entries(options) as [T, string][]).map(([key, label]) => (
          <label
            key={key}
            className="flex cursor-pointer items-center gap-2 rounded-md border px-3 py-1.5 text-sm has-checked:border-primary has-checked:bg-primary/10 has-checked:font-medium has-focus-visible:ring-[3px] has-focus-visible:ring-ring/50"
          >
            <input
              type="radio"
              name={name}
              value={key}
              checked={value === key}
              onChange={() => onChange(key)}
              className="sr-only"
            />
            {swatch && <span aria-hidden className={`size-4 rounded-full ${swatch[key]}`} />}
            {label}
          </label>
        ))}
      </div>
    </fieldset>
  );
}

function PeriodFields({ post }: { post?: AdminPost }) {
  const [today] = useState(() => kstDay(Date.now()));
  const [firstDay, setFirstDay] = useState(post ? kstDay(post.startsAt) : today);
  const [lastDay, setLastDay] = useState(() =>
    post ? lastKstDay(post.endsAt) : kstDay(Date.now() + WEEK_MS),
  );
  return (
    <fieldset className="flex flex-col gap-1">
      <legend className="mb-1 text-sm font-medium">기간</legend>
      <div className="flex flex-wrap items-center gap-2">
        <DatePicker
          name="firstDay"
          label="시작하는 날"
          value={firstDay}
          today={today}
          onChange={(day) => {
            setFirstDay(day);
            // 끝이 시작보다 앞서지 않게 함께 옮긴다
            if (lastDay < day) {
              setLastDay(day);
            }
          }}
        />
        <span aria-hidden>~</span>
        <DatePicker
          name="lastDay"
          label="끝나는 날"
          value={lastDay}
          today={today}
          min={firstDay}
          onChange={setLastDay}
        />
      </div>
      <p className="text-xs text-muted-foreground">
        시작하는 날 0시부터 끝나는 날 밤 12시까지 보입니다. (한국 시간)
      </p>
    </fieldset>
  );
}

function PostFields({ post }: { post?: AdminPost }) {
  const [placement, setPlacement] = useState<Placement>(post?.placement ?? "EVENT");
  const [tone, setTone] = useState<Tone>(post?.tone ?? "BLUE");
  return (
    <>
      <Choices
        legend="보일 자리"
        name="placement"
        options={PLACEMENT_LABEL}
        value={placement}
        onChange={setPlacement}
      />
      <Labeled label="제목">
        {(id) => (
          <Input id={id} name="title" maxLength={TITLE_MAX_LENGTH} defaultValue={post?.title} />
        )}
      </Labeled>
      <Labeled label="설명">
        {(id) => (
          <Textarea
            id={id}
            name="description"
            rows={placement === "NOTICE" ? 6 : 2}
            maxLength={descriptionMaxLength(placement)}
            defaultValue={post?.description}
          />
        )}
      </Labeled>
      {placement === "EVENT" && <CouponSelect couponId={post?.couponId ?? null} />}
      {(placement === "HOME_BANNER" || placement === "POPUP") && (
        <Labeled
          key={placement}
          label="누르면 갈 주소"
          hint={`이 사이트의 경로(/events, /?category=digital)나 https://로 시작하는 다른 사이트 주소. 다른 사이트는 새 창으로 열립니다${placement === "POPUP" ? ". 비우면 자세히 보기 버튼이 없습니다." : ""}`}
        >
          {(id) => (
            <Input
              id={id}
              name="linkPath"
              className="max-w-md"
              defaultValue={post?.linkPath ?? (placement === "HOME_BANNER" ? "/events" : "")}
            />
          )}
        </Labeled>
      )}
      {placement === "HOME_BANNER" && (
        <Choices
          legend="배경색"
          name="tone"
          options={TONE_LABEL}
          value={tone}
          onChange={setTone}
          swatch={TONE_SWATCH}
        />
      )}
      <PeriodFields post={post} />
      <Labeled label="순서" hint="작은 숫자가 먼저, 같으면 새로 시작한 것이 먼저 나옵니다.">
        {(id) => (
          <Input
            id={id}
            name="sortOrder"
            inputMode="numeric"
            className="w-24"
            defaultValue={post?.sortOrder ?? 100}
          />
        )}
      </Labeled>
    </>
  );
}

function PostRow({ post, couponName }: { post: AdminPost; couponName?: string }) {
  const queryClient = useQueryClient();
  const [editing, setEditing] = useState(false);
  const phase = postPhase(post, new Date());
  const refresh = () => queryClient.invalidateQueries({ queryKey: ["admin-posts"] });
  const toggle = useMutation({
    mutationFn: () => setPostEnabled(post.id, !post.enabled),
    onError: (e) => showError(failureMessage(e)),
    onSettled: refresh,
  });

  async function save(formData: FormData): Promise<SubmitResult> {
    const input = parsePostInput(formData, post);
    if (!input.ok) {
      return { error: input.error };
    }
    await savePost(input.value, post.id);
    await refresh();
    setEditing(false);
    return {};
  }

  return (
    <li className="flex flex-col gap-3 py-3">
      <div className="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
        <div className="flex min-w-0 flex-1 flex-col gap-1">
          <span className="flex flex-wrap items-center gap-2">
            <span className={`rounded-full px-2 py-0.5 text-xs font-medium ${PHASE_STYLE[phase]}`}>
              {POST_PHASE_LABEL[phase]}
            </span>
            <span className="font-medium break-words">{post.title}</span>
          </span>
          <span className="break-words text-muted-foreground">
            {PLACEMENT_LABEL[post.placement]}
            {couponName && ` · ${couponName}`}
            {post.linkPath && ` · ${post.linkPath}`}
          </span>
          <span className="text-xs text-muted-foreground">
            {dayText(kstDay(post.startsAt))} ~ {dayText(lastKstDay(post.endsAt))} · 순서{" "}
            {post.sortOrder}
          </span>
        </div>
        <div className="flex shrink-0 gap-2">
          <Button
            type="button"
            size="sm"
            variant="outline"
            aria-label={`${post.title} ${post.enabled ? "끄기" : "켜기"}`}
            disabled={toggle.isPending}
            onClick={() => toggle.mutate()}
          >
            {post.enabled ? "끄기" : "켜기"}
          </Button>
          <Button
            type="button"
            size="sm"
            variant="ghost"
            aria-label={`${post.title} ${editing ? "고치기 닫기" : "고치기"}`}
            aria-expanded={editing}
            onClick={() => setEditing(!editing)}
          >
            {editing ? "닫기" : "고치기"}
          </Button>
        </div>
      </div>
      {editing && (
        <div className="rounded-lg border p-4">
          <ActionForm label={`${post.title} 고치기`} submitLabel="저장" onSubmit={save}>
            <PostFields post={post} />
          </ActionForm>
        </div>
      )}
    </li>
  );
}

function PostList() {
  const posts = useQuery({ queryKey: ["admin-posts"], queryFn: listPosts });
  const coupons = useCoupons();
  if (posts.isPending) {
    return <ListSkeleton rows={3} />;
  }
  if (posts.isError) {
    return <LoadError error={posts.error} retry={() => posts.refetch()} />;
  }
  if (posts.data.length === 0) {
    return <p className="text-sm text-muted-foreground">아직 올린 게시물이 없습니다.</p>;
  }
  return (
    <ul aria-label="게시물 목록" className="flex flex-col divide-y text-sm">
      {posts.data.map((post) => (
        <PostRow
          key={post.id}
          post={post}
          couponName={coupons.data?.find((c) => c.id === post.couponId)?.name}
        />
      ))}
    </ul>
  );
}

/** 이벤트·홈 배너·공지·팝업 관리 (ADR 0059). 켜졌고 기간 안인 것만 사용자 화면에 보인다 */
export function PostsPage() {
  const queryClient = useQueryClient();
  const [created, setCreated] = useState(0);

  async function create(formData: FormData): Promise<SubmitResult> {
    const input = parsePostInput(formData);
    if (!input.ok) {
      return { error: input.error };
    }
    const post = await savePost(input.value);
    await queryClient.invalidateQueries({ queryKey: ["admin-posts"] });
    // 다음 게시물을 위해 입력을 처음 값으로 다시 그린다
    setCreated((n) => n + 1);
    return { saved: `"${post.title}" 게시물을 올렸습니다. 시작하는 날부터 보입니다.` };
  }

  return (
    <Page title="게시물 관리">
      <Section title="게시물 관리">
        <p className="text-sm text-muted-foreground">
          켜져 있고 기간 안인 것만 쇼핑몰에 보입니다. 이벤트는 이벤트 화면에, 배너는 홈 위쪽에,
          공지는 공지사항 화면과 홈 맨 위 한 줄에, 팝업은 홈을 열 때 나옵니다.
        </p>
        <PostList />
      </Section>
      <Section title="새로 올리기">
        <ActionForm label="게시물 올리기" submitLabel="올리기" onSubmit={create}>
          <PostFields key={created} />
        </ActionForm>
      </Section>
    </Page>
  );
}
