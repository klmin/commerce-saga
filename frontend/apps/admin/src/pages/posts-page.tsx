import { Button } from "@commerce/ui/button";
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
import { failureMessage, formatTime, won } from "@/lib/format";
import {
  DESCRIPTION_MAX_LENGTH,
  parsePostInput,
  type Placement,
  PLACEMENT_LABEL,
  POST_PHASE_LABEL,
  postPhase,
  TITLE_MAX_LENGTH,
  toKstInput,
  TONE_LABEL,
} from "@/lib/post-input";

import { ActionForm, type SubmitResult } from "./product-forms";

const WEEK_MS = 7 * 24 * 60 * 60 * 1000;
const SELECT =
  "h-9 w-full max-w-md rounded-md border border-input bg-transparent px-2 text-sm dark:bg-input/30";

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

function PostFields({ post }: { post?: AdminPost }) {
  const [placement, setPlacement] = useState<Placement>(post?.placement ?? "EVENT");
  const [opened] = useState(() => Date.now());
  return (
    <>
      <Labeled label="보일 자리">
        {(id) => (
          <select
            id={id}
            name="placement"
            value={placement}
            onChange={(e) => setPlacement(e.currentTarget.value as Placement)}
            className={SELECT}
          >
            {Object.entries(PLACEMENT_LABEL).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        )}
      </Labeled>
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
            rows={2}
            maxLength={DESCRIPTION_MAX_LENGTH}
            defaultValue={post?.description}
          />
        )}
      </Labeled>
      {placement === "EVENT" ? (
        <CouponSelect couponId={post?.couponId ?? null} />
      ) : (
        <>
          <Labeled label="누르면 갈 주소" hint="이 사이트의 경로. 예: /events, /?category=digital">
            {(id) => <Input id={id} name="linkPath" defaultValue={post?.linkPath ?? "/events"} />}
          </Labeled>
          <Labeled label="배경색">
            {(id) => (
              <select id={id} name="tone" defaultValue={post?.tone ?? "BLUE"} className={SELECT}>
                {Object.entries(TONE_LABEL).map(([value, label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
              </select>
            )}
          </Labeled>
        </>
      )}
      <div className="flex flex-wrap gap-3">
        <Labeled label="시작 (한국 시간)">
          {(id) => (
            <Input
              id={id}
              name="startsAt"
              type="datetime-local"
              className="w-56"
              defaultValue={toKstInput(post?.startsAt ?? opened)}
            />
          )}
        </Labeled>
        <Labeled label="끝 (한국 시간)">
          {(id) => (
            <Input
              id={id}
              name="endsAt"
              type="datetime-local"
              className="w-56"
              defaultValue={toKstInput(post?.endsAt ?? opened + WEEK_MS)}
            />
          )}
        </Labeled>
      </div>
      <Labeled label="순서" hint="작은 숫자가 먼저 나옵니다.">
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
  const refresh = () => queryClient.invalidateQueries({ queryKey: ["admin-posts"] });
  const toggle = useMutation({
    mutationFn: () => setPostEnabled(post.id, !post.enabled),
    onError: (e) => showError(failureMessage(e)),
    onSettled: refresh,
  });

  async function save(formData: FormData): Promise<SubmitResult> {
    const input = parsePostInput(formData);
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
      <div className="flex items-start justify-between gap-4">
        <div className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className="font-medium break-words">{post.title}</span>
          <span className="text-muted-foreground">
            {PLACEMENT_LABEL[post.placement]} · {POST_PHASE_LABEL[postPhase(post, new Date())]}
            {couponName && ` · ${couponName}`}
            {post.linkPath && ` · ${post.linkPath}`}
          </span>
          <span className="text-xs text-muted-foreground">
            {formatTime(post.startsAt)} ~ {formatTime(post.endsAt)} · 순서 {post.sortOrder}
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

/** 이벤트와 홈 배너 관리 (ADR 0059). 켜졌고 기간 안인 것만 사용자 화면에 보인다 */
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
    return { saved: `"${post.title}" 게시물을 올렸습니다. 시작 시각이 되면 보입니다.` };
  }

  return (
    <Page title="이벤트·배너 관리">
      <Section title="이벤트·배너 관리">
        <p className="text-sm text-muted-foreground">
          켜져 있고 기간 안인 것만 쇼핑몰에 보입니다. 이벤트는 이벤트 화면에, 배너는 홈 위쪽에
          나옵니다.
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
