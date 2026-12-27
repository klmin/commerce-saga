import { routerBasename } from "@commerce/bff/base";
import { loginFailed } from "@commerce/bff/api";
import {
  createQueryClient,
  LoginFailed,
  SessionGate,
  SessionReady,
  useSignedIn,
} from "@commerce/bff/session";
import { ErrorAlertHost } from "@commerce/ui/error-alert";
import { ToastHost } from "@commerce/ui/toast";
import { createBrowserRouter, Link, Outlet, ScrollRestoration, useMatches } from "react-router";

import { LegalLinks } from "@/components/legal-links";
import { SiteHeader } from "@/components/site-header";
import { useVisit } from "@/hooks/use-visit";
import { CartPage } from "@/pages/cart-page";
import { CouponsPage } from "@/pages/coupons-page";
import { EventsPage } from "@/pages/events-page";
import { NoticesPage } from "@/pages/notices-page";
import { NotificationsPage, PaymentsPage, PointsPage } from "@/pages/history-pages";
import { HomePage } from "@/pages/home-page";
import { PrivacyPage, PublicLayout, TermsPage } from "@/pages/legal-pages";
import { NewOrderPage } from "@/pages/new-order-page";
import { OrderDetailPage } from "@/pages/order-detail-page";
import { OrdersPage } from "@/pages/orders-page";
import { PaymentFailPage, PaymentSuccessPage } from "@/pages/payment-return-pages";
import { ProductDetailPage } from "@/pages/product-detail-page";
import { ErrorPage, NotFoundPage } from "@/pages/not-found-page";
import { WishesPage } from "@/pages/wishes-page";

export const queryClient = createQueryClient();

/** 로그인하지 않아도 보는 화면 (라우트 handle). 표시하지 않은 화면은 로그인이 필요하다 */
const GUEST = { guest: true };

function useGuestRoute(): boolean {
  return useMatches().some((match) => match.handle === GUEST);
}

/** 로그인이 실패하면 Gateway 가 홈으로 돌려보낸다. 상품은 그대로 보이고 위에 안내만 */
function LoginFailedNotice() {
  return !useSignedIn() && loginFailed() ? <LoginFailed /> : null;
}

function VisitReporter() {
  useVisit();
  return null;
}

/**
 * 상품은 로그인하지 않아도 보고, 장바구니·주문·내 정보는 로그인이 필요하다(지금 사용자를 /api/me 로 확인).
 * 확인 전에는 화면 틀도 그리지 않는다(SessionReady): 로그인 화면으로 넘어갈 때 헤더·푸터가 잠깐 보이지 않게
 */
function Layout() {
  const guest = useGuestRoute();
  return (
    <SessionReady guest={guest}>
      <VisitReporter />
      <div className="flex min-h-svh flex-col">
        <SiteHeader />
        <div className="flex flex-1 flex-col">
          {guest ? (
            <>
              <LoginFailedNotice />
              <Outlet />
            </>
          ) : (
            <SessionGate>
              <Outlet />
            </SessionGate>
          )}
        </div>
        <footer className="border-t">
          <div className="mx-auto flex w-full max-w-6xl flex-wrap justify-between gap-x-6 gap-y-2 px-4 py-6 text-xs text-muted-foreground">
            <p>Orderly · 포트폴리오용 쇼핑 데모입니다. 실제 결제는 일어나지 않습니다.</p>
            <div className="flex flex-wrap gap-4">
              <Link to="/notices" className="underline underline-offset-4">
                공지사항
              </Link>
              <LegalLinks />
            </div>
          </div>
        </footer>
      </div>
      <ErrorAlertHost />
      <ToastHost />
    </SessionReady>
  );
}

/** 새 화면은 맨 위부터, 뒤로·앞으로 가면 보던 자리부터 보인다. 화면 틀이 바뀌어도 자리를 잊지 않게 가장 바깥에 둔다 */
function Root() {
  return (
    <>
      <Outlet />
      <ScrollRestoration />
    </>
  );
}

// 화면 경로는 Gateway·SAS 경로(/api, /oauth2, /login, /logout 등, 설계 문서 7-1)를 쓰지 않는다
export const router = createBrowserRouter(
  [
    {
      element: <Root />,
      errorElement: <ErrorPage />,
      children: [
        {
          element: <PublicLayout />,
          errorElement: <ErrorPage />,
          children: [
            { path: "privacy", element: <PrivacyPage /> },
            { path: "terms", element: <TermsPage /> },
          ],
        },
        {
          element: <Layout />,
          errorElement: <ErrorPage />,
          children: [
            { index: true, element: <HomePage />, handle: GUEST },
            { path: "products/:productId", element: <ProductDetailPage />, handle: GUEST },
            { path: "events", element: <EventsPage />, handle: GUEST },
            { path: "notices", element: <NoticesPage />, handle: GUEST },
            { path: "cart", element: <CartPage /> },
            { path: "orders", element: <OrdersPage /> },
            { path: "orders/new", element: <NewOrderPage /> },
            { path: "orders/:orderId", element: <OrderDetailPage /> },
            // 토스 결제창에서 돌아오는 주소 (ADR 0043)
            { path: "orders/:orderId/payment/success", element: <PaymentSuccessPage /> },
            { path: "orders/:orderId/payment/fail", element: <PaymentFailPage /> },
            { path: "wishes", element: <WishesPage /> },
            { path: "points", element: <PointsPage /> },
            { path: "coupons", element: <CouponsPage /> },
            { path: "payments", element: <PaymentsPage /> },
            { path: "notifications", element: <NotificationsPage /> },
            { path: "*", element: <NotFoundPage />, handle: GUEST },
          ],
        },
      ],
    },
  ],
  { basename: routerBasename() },
);
