import { ApiError } from "@commerce/bff/api";
import { useMe } from "@commerce/bff/session";
import { Button } from "@commerce/ui/button";
import { Dialog } from "@commerce/ui/dialog";
import { showError } from "@commerce/ui/error-alert";
import { Input } from "@commerce/ui/input";
import { LoadError, Page, Section } from "@commerce/ui/page";
import { ListSkeleton } from "@commerce/ui/skeletons";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type FormEvent, useState } from "react";
import { Link, useSearchParams } from "react-router";

import { adminChanges, findMembers, isSuperAdmin, type Member, setAdmin } from "@/api/admins";
import { failureMessage, formatTime, pageNumber } from "@/lib/format";
import { NotFoundPage } from "@/pages/not-found-page";

/** 최고 관리자가 다른 회원에게 관리자 권한을 주고 뺀다. 메뉴를 숨기는 것은 편의이고 검사는 서버가 한다 */
export function AdminsPage() {
  const me = useMe();
  if (!me.data) {
    return null;
  }
  return isSuperAdmin(me.data) ? (
    <Page title="관리자 권한">
      <Members />
      <Changes />
    </Page>
  ) : (
    <NotFoundPage />
  );
}

function Members() {
  const [params, setParams] = useSearchParams();
  const keyword = params.get("q")?.trim() ?? "";
  const members = useQuery({
    queryKey: ["admins", "members", keyword],
    queryFn: () => findMembers(keyword),
  });

  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const q = String(new FormData(event.currentTarget).get("q") ?? "").trim();
    setParams(q ? { q } : {}, { preventScrollReset: true });
  }

  return (
    <Section title="관리자 권한">
      <p className="text-sm text-muted-foreground">
        권한을 주면 상품, 쿠폰, 매출 등 관리자 화면을 모두 쓸 수 있습니다. 준 권한도 뺀 권한도 이미
        로그인한 화면에는 길게는 15분 뒤에 반영됩니다.
      </p>
      <form role="search" onSubmit={search} className="flex gap-2">
        <Input
          key={keyword}
          name="q"
          defaultValue={keyword}
          maxLength={30}
          aria-label="회원 찾기"
          placeholder="아이디 앞부분이나 닉네임"
        />
        <Button type="submit" variant="outline">
          찾기
        </Button>
      </form>
      <div className="flex items-center justify-between pt-2 text-sm">
        <h3 className="font-medium">{keyword ? `"${keyword}" 검색 결과` : "지금 관리자"}</h3>
        {keyword && (
          <Link to="/admins" preventScrollReset className="underline underline-offset-4">
            지금 관리자 보기
          </Link>
        )}
      </div>
      {members.isError ? (
        <LoadError error={members.error} retry={() => void members.refetch()} />
      ) : !members.data ? (
        <ListSkeleton rows={3} />
      ) : members.data.items.length === 0 ? (
        <p className="text-sm text-muted-foreground">찾는 회원이 없습니다.</p>
      ) : (
        <ul aria-label="회원" className="flex flex-col divide-y text-sm">
          {members.data.items.map((m) => (
            <MemberRow key={m.id} member={m} />
          ))}
        </ul>
      )}
      {members.data?.hasNext && (
        <p className="text-sm text-muted-foreground">더 있습니다. 아이디를 더 길게 써 보세요.</p>
      )}
    </Section>
  );
}

function MemberRow({ member }: { member: Member }) {
  const [asking, setAsking] = useState(false);
  const queryClient = useQueryClient();
  const change = useMutation({
    mutationFn: () => setAdmin(member.id, !member.admin),
    onError: (e) =>
      showError(e instanceof ApiError && e.status !== 403 ? e.message : failureMessage(e)),
    onSettled: () => {
      setAsking(false);
      return queryClient.invalidateQueries({ queryKey: ["admins"] });
    },
  });
  const name = member.loginId ?? `${member.nickname} (소셜)`;
  const action = member.admin ? "권한 빼기" : "권한 주기";
  return (
    <li className="flex items-center justify-between gap-4 py-3">
      <div className="min-w-0">
        <p className="font-medium break-words">{name}</p>
        <p className="text-xs text-muted-foreground">
          {member.nickname}
          {member.admin && ` · ${member.superAdmin ? "최고 관리자" : "관리자"}`}
        </p>
      </div>
      {!member.superAdmin && (
        <Button
          type="button"
          size="sm"
          variant="outline"
          className="shrink-0"
          aria-label={`${name} ${action}`}
          onClick={() => setAsking(true)}
        >
          {action}
        </Button>
      )}
      {asking && (
        <Dialog
          title={member.admin ? "관리자 권한을 뺄까요?" : "관리자 권한을 줄까요?"}
          description={`${name}\n닉네임: ${member.nickname}`}
          onClose={() => setAsking(false)}
        >
          <div className="flex justify-end gap-2">
            <Button type="button" variant="outline" onClick={() => setAsking(false)}>
              취소
            </Button>
            <Button type="button" disabled={change.isPending} onClick={() => change.mutate()}>
              {action}
            </Button>
          </div>
        </Dialog>
      )}
    </li>
  );
}

function Changes() {
  const [params] = useSearchParams();
  const page = pageNumber(params.get("page"));
  const changes = useQuery({
    queryKey: ["admins", "changes", page],
    queryFn: () => adminChanges(page),
  });
  const toPage = (n: number) => {
    const next = new URLSearchParams(params);
    if (n > 0) {
      next.set("page", String(n));
    } else {
      next.delete("page");
    }
    return { search: next.toString() };
  };
  return (
    <Section title="바꾼 기록">
      {changes.isError ? (
        <LoadError error={changes.error} retry={() => void changes.refetch()} />
      ) : !changes.data ? (
        <ListSkeleton rows={3} />
      ) : changes.data.items.length === 0 ? (
        <p className="text-sm text-muted-foreground">기록이 없습니다.</p>
      ) : (
        <ul aria-label="바꾼 기록" className="flex flex-col divide-y text-sm">
          {changes.data.items.map((c) => (
            <li key={c.id} className="flex flex-col gap-1 py-3">
              <p className="break-words">
                <span className="font-medium">{c.user}</span> 관리자 권한을{" "}
                {c.granted ? "줌" : "뺌"}
              </p>
              <p className="text-xs text-muted-foreground">
                {c.changedBy} · {formatTime(c.changedAt)}
              </p>
            </li>
          ))}
        </ul>
      )}
      <nav aria-label="기록 쪽" className="flex gap-2">
        {page > 0 && (
          <Button variant="outline" size="sm" asChild>
            <Link to={toPage(page - 1)} preventScrollReset>
              이전
            </Link>
          </Button>
        )}
        {changes.data?.hasNext && (
          <Button variant="outline" size="sm" asChild>
            <Link to={toPage(page + 1)} preventScrollReset>
              다음
            </Link>
          </Button>
        )}
      </nav>
    </Section>
  );
}
