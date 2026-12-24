import { appConfig } from "@/configs/app.config";

/** 整頁導向登入頁,並由 proxy.ts 清掉失效的登入 cookie(HttpOnly,前端程式碼刪不掉)。 */
export function leaveForLogin(): void {
  window.location.assign(appConfig.routes.sessionExpired);
}
