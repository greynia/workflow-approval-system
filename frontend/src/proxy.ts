import createMiddleware from "next-intl/middleware";
import { NextResponse, type NextRequest } from "next/server";
import { routing } from "./i18n/routing";
import { appConfig } from "./configs/app.config";
import { REFRESH_TOKEN_COOKIE, TOKEN_COOKIE } from "./constants/app.constant";

const intlMiddleware = createMiddleware(routing);

// 公開路徑:未登入使用者可以訪問,已登入使用者會被 redirect 回首頁。
// localePrefix 設為 "never",所以路徑不含 locale 前綴。
const PUBLIC_PATHS: readonly string[] = [appConfig.routes.login];

function isPublicPath(pathname: string): boolean {
  return PUBLIC_PATHS.some(
    (p) => pathname === p || pathname.startsWith(`${p}/`)
  );
}

// 後端不再接受的 cookie 要在這裡清掉。留著的話,下面的檢查會以為已登入而把 /login 導回首頁,
// 首頁又收到 401 導回 /login,無限循環。
function clearSession(request: NextRequest) {
  const response = NextResponse.redirect(new URL(appConfig.routes.login, request.url));
  response.cookies.delete(TOKEN_COOKIE);
  response.cookies.delete(REFRESH_TOKEN_COOKIE);
  return response;
}

export default function middleware(request: NextRequest) {
  const { pathname, searchParams } = request.nextUrl;
  // 瀏覽器會在 1 小時後丟掉登入 cookie。還有 refresh token 就放行,由 base-service.ts 更新登入。
  const hasSession = request.cookies.has(TOKEN_COOKIE) || request.cookies.has(REFRESH_TOKEN_COOKIE);
  const publicPath = isPublicPath(pathname);

  if (publicPath && searchParams.has("expired")) {
    return clearSession(request);
  }

  // 已登入還訪問 /login:直接送回首頁,避免重複登入。
  if (hasSession && publicPath) {
    return NextResponse.redirect(new URL(appConfig.routes.home, request.url));
  }

  // 未登入訪問受保護頁面:擋下來送回 /login。
  // 這裡是 coarse check — 只確認 cookie 存在,不驗證內容。
  // Cookie 內容失效時,由 base-service.ts 的 axios 攔截器處理(收到 401 先更新登入,更新失敗才導向 sessionExpired)。
  if (!hasSession && !publicPath) {
    return NextResponse.redirect(new URL(appConfig.routes.login, request.url));
  }

  // 通過 auth 檢查後,交給 next-intl 處理 locale。
  return intlMiddleware(request);
}

export const config = {
  matcher: ["/((?!api|_next|_vercel|.*\\..*).*)"],
};
