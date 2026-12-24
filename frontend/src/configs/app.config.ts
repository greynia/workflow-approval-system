// Locale 相關的設定不放在這裡 — i18n/routing.ts 是 next-intl 的權威來源,
// 需要 defaultLocale / supportedLocales 時,呼叫端直接 import routing。
export const appConfig = {
  apiBaseUrl: "/api",
  routes: {
    login: "/login",
    // proxy.ts 看到 expired 會先清掉登入 cookie,再導向 /login。
    sessionExpired: "/login?expired=1",
    home: "/",
    requests: "/requests",
    requestsNew: "/requests/new",
    balances: "/balances",
    approvals: "/approvals",
    auditLogs: "/admin/audit-logs",
  },
} as const;
