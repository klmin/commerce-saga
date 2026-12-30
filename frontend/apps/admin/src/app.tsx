import { routerBasename } from "@commerce/bff/base";
import {
  createQueryClient,
  LogoutForm,
  SessionGate,
  SessionReady,
  useMe,
} from "@commerce/bff/session";
import { displayName, type Me } from "@commerce/bff/me";
import { Brand } from "@commerce/ui/brand";
import { Button } from "@commerce/ui/button";
import { ErrorAlertHost } from "@commerce/ui/error-alert";
import { Page } from "@commerce/ui/page";
import { createBrowserRouter, Link, NavLink, Outlet, ScrollRestoration } from "react-router";

import { isSuperAdmin } from "@/api/admins";
import { AdminsPage } from "@/pages/admins-page";
import { CouponsPage } from "@/pages/coupons-page";
import { HomePage } from "@/pages/home-page";
import { ErrorPage, NotFoundPage } from "@/pages/not-found-page";
import { PostsPage } from "@/pages/posts-page";
import { ProductPage } from "@/pages/product-page";
import { ProductsPage } from "@/pages/products-page";
import { ReviewsPage } from "@/pages/reviews-page";
import {
  CustomerPage,
  CustomersPage,
  ProductSalesPage,
  ProductStatsPage,
} from "@/pages/stats-detail-pages";
import { StatsPage } from "@/pages/stats-page";

export const queryClient = createQueryClient();

const isAdmin = (me: Me) => me.roles.includes("ADMIN");

function SiteHeader() {
  const me = useMe();
  return (
    // 사용자 화면(흰 헤더)과 한눈에 구분되게 어두운 헤더 + 주황 띠 (관리자 화면은 늘 이 색)
    <header className="sticky top-0 z-40 border-t-4 border-t-primary bg-zinc-900 text-zinc-50">
      <div className="mx-auto flex w-full max-w-6xl flex-wrap items-center justify-between gap-2 px-4 py-3">
        <Link to="/" aria-label="Orderly 관리자 홈">
          <Brand label="관리자" labelClassName="bg-primary text-primary-foreground" />
        </Link>
        {me.data && isAdmin(me.data) && (
          <nav className="flex flex-wrap items-center justify-end gap-x-1 gap-y-2">
            <Button variant="ghost" size="sm" asChild>
              <NavLink
                to="/stats"
                className="text-zinc-300 hover:bg-white/10 hover:text-white aria-[current=page]:bg-white/15 aria-[current=page]:text-white"
              >
                통계
              </NavLink>
            </Button>
            <Button variant="ghost" size="sm" asChild>
              <NavLink
                to="/products"
                className="text-zinc-300 hover:bg-white/10 hover:text-white aria-[current=page]:bg-white/15 aria-[current=page]:text-white"
              >
                상품 관리
              </NavLink>
            </Button>
            <Button variant="ghost" size="sm" asChild>
              <NavLink
                to="/coupons"
                className="text-zinc-300 hover:bg-white/10 hover:text-white aria-[current=page]:bg-white/15 aria-[current=page]:text-white"
              >
                쿠폰 관리
              </NavLink>
            </Button>
            <Button variant="ghost" size="sm" asChild>
              <NavLink
                to="/posts"
                className="text-zinc-300 hover:bg-white/10 hover:text-white aria-[current=page]:bg-white/15 aria-[current=page]:text-white"
              >
                게시물
              </NavLink>
            </Button>
            <Button variant="ghost" size="sm" asChild>
              <NavLink
                to="/reviews"
                className="text-zinc-300 hover:bg-white/10 hover:text-white aria-[current=page]:bg-white/15 aria-[current=page]:text-white"
              >
                리뷰 관리
              </NavLink>
            </Button>
            {isSuperAdmin(me.data) && (
              <Button variant="ghost" size="sm" asChild>
                <NavLink
                  to="/admins"
                  className="text-zinc-300 hover:bg-white/10 hover:text-white aria-[current=page]:bg-white/15 aria-[current=page]:text-white"
                >
                  관리자 권한
                </NavLink>
              </Button>
            )}
            <span className="hidden px-2 text-sm text-zinc-400 sm:inline" title={me.data.userId}>
              {displayName(me.data)}
            </span>
            {/* 로그아웃 버튼(outline)은 배경만 bg-background 라 어두운 헤더의 흰 글자를 물려받지 않게 글자색을 되돌린다 */}
            <div className="text-foreground">
              <LogoutForm />
            </div>
          </nav>
        )}
      </div>
    </header>
  );
}

/**
 * 관리자가 아니면 화면이 없다. 다른 화면으로 저절로 보내지 않고, 갈 곳을 고르게 한다.
 * 로그아웃하면 이 화면의 홈으로 돌아와 로그인 화면이 열린다. 권한 검사는 Gateway(/api/admin/** = ADMIN)·서비스가 토큰으로 한다
 */
function NotAdmin() {
  const me = useMe().data;
  return (
    <Page>
      <h1 className="text-xl font-semibold">관리자만 볼 수 있는 화면입니다</h1>
      <p className="text-sm text-muted-foreground">
        {me && `지금 ${displayName(me)}으로 로그인했습니다. `}관리자 역할이 있는 계정으로 다시
        로그인하세요.
      </p>
      <div className="flex flex-wrap gap-2">
        {me?.shopUrl && (
          <Button size="sm" asChild>
            <a href={me.shopUrl}>쇼핑몰로 가기</a>
          </Button>
        )}
        <LogoutForm label="다른 계정으로 로그인" />
      </div>
    </Page>
  );
}

/**
 * 모든 화면은 ADMIN 역할로 로그인해야 한다(지금 사용자를 /api/me 로 확인, 없으면 로그인 시작).
 * 확인 전에는 화면 틀도 그리지 않는다(SessionReady): 로그인 화면으로 넘어갈 때 헤더·푸터가 잠깐 보이지 않게.
 * 새 화면은 맨 위부터, 뒤로·앞으로 가면 보던 자리부터 보인다. 화면 아래쪽 목록만 바꾸는 링크는 preventScrollReset 을 붙인다
 */
function Layout() {
  return (
    <SessionReady>
      <div className="flex min-h-svh flex-col bg-muted/30">
        <SiteHeader />
        <div className="flex flex-1 flex-col">
          <SessionGate allow={isAdmin} denied={<NotAdmin />}>
            <Outlet />
          </SessionGate>
        </div>
        <footer className="border-t bg-background">
          <p className="mx-auto w-full max-w-6xl px-4 py-4 text-xs text-muted-foreground">
            Orderly 관리자 · 바꾼 내용은 관리 이력에 남습니다.
          </p>
        </footer>
      </div>
      <ErrorAlertHost />
      <ScrollRestoration />
    </SessionReady>
  );
}

// 화면 경로는 Gateway·SAS 경로(/api, /oauth2, /login, /logout 등, 설계 문서 7-1)를 쓰지 않는다.
// 앞 경로(경로 방식의 /admin/)는 <base href> 로 받는다: 앱 안의 경로는 늘 루트 기준
export const router = createBrowserRouter(
  [
    {
      element: <Layout />,
      errorElement: <ErrorPage />,
      children: [
        { index: true, element: <HomePage /> },
        { path: "products", element: <ProductsPage /> },
        { path: "products/:productId", element: <ProductPage /> },
        { path: "stats", element: <StatsPage /> },
        { path: "stats/customers", element: <CustomersPage /> },
        { path: "stats/customers/:userId", element: <CustomerPage /> },
        { path: "stats/products", element: <ProductSalesPage /> },
        { path: "stats/products/:productId", element: <ProductStatsPage /> },
        { path: "coupons", element: <CouponsPage /> },
        { path: "posts", element: <PostsPage /> },
        { path: "reviews", element: <ReviewsPage /> },
        { path: "admins", element: <AdminsPage /> },
        { path: "*", element: <NotFoundPage /> },
      ],
    },
  ],
  { basename: routerBasename() },
);
