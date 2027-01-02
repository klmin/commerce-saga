import { startLogin } from "@commerce/bff/api";
import { LogoutForm, useMe } from "@commerce/bff/session";
import { displayName } from "@commerce/bff/me";
import { Brand } from "@commerce/ui/brand";
import { Button } from "@commerce/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@commerce/ui/dropdown-menu";
import { Input } from "@commerce/ui/input";
import { useQuery } from "@tanstack/react-query";
import { useEffect, useRef } from "react";
import { Link, NavLink, useLocation, useNavigate, useSearchParams } from "react-router";

import { getCart } from "@/api/cart";
import { NotificationBell } from "@/components/notification-bell";
import { categoryUrl, headerSearchUrl } from "@/lib/search";
import { useCategories } from "@/hooks/use-categories";

/** 홈(상품 목록)에서만 지금 URL 의 검색 조건을 이어 쓴다. 다른 화면의 ?page 등은 검색 조건이 아니다 */
function useHomeParams(): URLSearchParams {
  const { pathname } = useLocation();
  const [params] = useSearchParams();
  return pathname === "/" ? params : new URLSearchParams();
}

/** 상품 검색창. 검색어는 홈 URL(?q=)로 넘기고, 고른 카테고리는 유지한다 */
function HeaderSearch() {
  const navigate = useNavigate();
  const { pathname } = useLocation();
  const params = useHomeParams();
  const q = params.get("q") ?? "";
  return (
    <form
      role="search"
      aria-label="상품 검색"
      className="order-last flex w-full gap-2 md:order-none md:max-w-md md:flex-1"
      onSubmit={(e) => {
        e.preventDefault();
        void navigate(
          headerSearchUrl(String(new FormData(e.currentTarget).get("q") ?? ""), params),
        );
      }}
    >
      <label htmlFor="header-q" className="sr-only">
        상품 검색어
      </label>
      {/* 검색어·카테고리·화면이 바뀌면 지금 적용된 검색어로 다시 채운다(쓰고 검색하지 않은 글자는 버린다).
          필터·정렬만 바뀔 때는 쓰던 글자와 포커스를 지킨다 */}
      <Input
        key={JSON.stringify([pathname, params.get("category"), q])}
        id="header-q"
        name="q"
        type="search"
        maxLength={100}
        placeholder="상품을 검색해 보세요"
        defaultValue={q}
      />
      <Button type="submit" variant="secondary">
        검색
      </Button>
    </form>
  );
}

/** 장바구니 줄 수. 담기·수량 변경·주문은 ["cart"] 캐시를 바꾸거나 다시 읽게 해 여기도 따라 바뀐다 */
function CartLink() {
  const cart = useQuery({ queryKey: ["cart"], queryFn: getCart });
  const count = cart.data?.items.length ?? 0;
  return (
    <Button variant="ghost" size="sm" asChild>
      <NavLink to="/cart" aria-label={count > 0 ? `장바구니 (${count}개)` : "장바구니"}>
        장바구니
        {count > 0 && (
          <span
            aria-hidden="true"
            className="rounded-full bg-primary px-1.5 text-xs leading-5 font-semibold text-primary-foreground"
          >
            {count}
          </span>
        )}
      </NavLink>
    </Button>
  );
}

const ACCOUNT_LINKS = [
  ["/wishes", "찜한 상품"],
  ["/points", "포인트"],
  ["/coupons", "쿠폰함"],
  ["/notifications", "알림"],
] as const;

/** 자주 쓰지 않는 내 정보는 메뉴 하나로 (좁은 화면에서도 헤더가 한 줄에 들어오게) */
function AccountMenu({
  devicesUrl,
  accountUrl,
}: {
  devicesUrl?: string | null;
  accountUrl?: string | null;
}) {
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="sm">
          내 정보 ▾
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        <DropdownMenuLabel>내 정보</DropdownMenuLabel>
        {ACCOUNT_LINKS.map(([to, label]) => (
          <DropdownMenuItem key={to} asChild>
            <Link to={to}>{label}</Link>
          </DropdownMenuItem>
        ))}
        {/* 내 계정·로그인 기기는 인증 화면(SAS 주소, Gateway 가 알려 줌) */}
        {(accountUrl || devicesUrl) && <DropdownMenuSeparator />}
        {accountUrl && (
          <DropdownMenuItem asChild>
            <a href={accountUrl}>내 계정</a>
          </DropdownMenuItem>
        )}
        {devicesUrl && (
          <DropdownMenuItem asChild>
            <a href={devicesUrl}>로그인 기기</a>
          </DropdownMenuItem>
        )}
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

/** 카테고리 메뉴 (ADR 0021)와 이벤트 (ADR 0058). 카테고리를 못 읽으면 그 메뉴만 빠지고 화면은 그대로 */
function CategoryNav() {
  const categories = useCategories();
  const { pathname } = useLocation();
  const params = useHomeParams();
  const active = pathname === "/" ? (params.get("category") ?? "") : null;
  const items = [{ code: "", name: "전체" }, ...(categories.data ?? [])];
  const list = useRef<HTMLUListElement>(null);
  const loaded = categories.data !== undefined;
  // 좁은 화면에서 고른 카테고리가 메뉴 밖에 있으면 가운데로 옮긴다. scrollIntoView 는 화면까지 세로로 움직일 수 있어 쓰지 않는다
  useEffect(() => {
    const item = list.current?.querySelector<HTMLElement>('[aria-current="page"]');
    if (list.current && item) {
      list.current.scrollLeft = item.offsetLeft - (list.current.clientWidth - item.offsetWidth) / 2;
    }
  }, [active, loaded]);
  return (
    <div className="border-t">
      <div className="mx-auto flex w-full max-w-6xl items-center px-4">
        <nav aria-label="카테고리" className="min-w-0 flex-1">
          <ul
            ref={list}
            className="relative flex h-10 items-center gap-1 overflow-x-auto text-sm whitespace-nowrap"
          >
            {categories.data &&
              items.map((c) => {
                const current = active === c.code;
                return (
                  <li key={c.code || "all"}>
                    <Link
                      to={categoryUrl(c.code || undefined, params)}
                      aria-current={current ? "page" : undefined}
                      className={
                        current
                          ? "rounded-full bg-primary px-3 py-1 font-medium text-primary-foreground"
                          : "rounded-full px-3 py-1 text-muted-foreground hover:bg-accent hover:text-accent-foreground"
                      }
                    >
                      {c.name}
                    </Link>
                  </li>
                );
              })}
          </ul>
        </nav>
        {/* 카테고리를 옆으로 밀어도 늘 보이게 목록 밖에 둔다 */}
        <NavLink
          to="/events"
          className="ml-2 shrink-0 border-l pl-4 text-sm font-semibold text-primary hover:underline aria-[current=page]:underline"
        >
          이벤트
        </NavLink>
      </div>
    </div>
  );
}

export function SiteHeader() {
  const me = useMe();
  return (
    <header className="sticky top-0 z-40 border-b bg-background/95 backdrop-blur supports-[backdrop-filter]:bg-background/80">
      <div className="relative mx-auto flex w-full max-w-6xl flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3 md:flex-nowrap">
        <Link to="/">
          <Brand />
        </Link>
        <HeaderSearch />
        {me.data && (
          <nav
            aria-label="내 메뉴"
            className="ml-auto flex items-center gap-1 max-sm:w-full max-sm:justify-between max-sm:gap-0 max-[359px]:[&_[data-slot]]:px-1 min-[360px]:max-sm:[&_[data-slot]]:px-2"
          >
            <CartLink />
            <Button variant="ghost" size="sm" asChild>
              <NavLink to="/orders" end={false}>
                주문 내역
              </NavLink>
            </Button>
            <AccountMenu devicesUrl={me.data.devicesUrl} accountUrl={me.data.accountUrl} />
            {/* 좁은 화면에서는 메뉴가 다음 줄이라 로고 줄의 오른쪽 끝에 둔다 */}
            <div className="max-sm:absolute max-sm:top-2.5 max-sm:right-6 sm:mr-5 lg:mr-3">
              <NotificationBell />
            </div>
            <span
              className="hidden px-2 text-sm text-muted-foreground lg:inline"
              title={me.data.userId}
            >
              {displayName(me.data)}
            </span>
            <LogoutForm />
          </nav>
        )}
        {me.data === undefined && me.isError && (
          <Button
            type="button"
            variant="outline"
            size="sm"
            className="ml-auto"
            disabled={me.isFetching}
            onClick={() => void me.refetch()}
          >
            로그인 확인 다시 시도
          </Button>
        )}
        {me.data === null && (
          <nav aria-label="내 메뉴" className="ml-auto flex items-center gap-1">
            <Button variant="ghost" size="sm" asChild>
              <Link to="/cart">장바구니</Link>
            </Button>
            {/* 가입은 로그인 화면에서 이어진다. 둘 다 끝나면 보던 화면으로 돌아온다 */}
            <Button type="button" size="sm" onClick={() => void startLogin(true)}>
              로그인 / 회원가입
            </Button>
          </nav>
        )}
      </div>
      <CategoryNav />
    </header>
  );
}
