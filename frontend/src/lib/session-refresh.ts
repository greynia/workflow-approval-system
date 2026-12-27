import axios from "axios";
import { appConfig } from "@/configs/app.config";

const LOCK_NAME = "workflow-session-refresh";
const REFRESHED_AT_KEY = "workflow-session-refreshed-at";

let refreshing: Promise<void> | null = null;

/**
 * 用 refresh token 換新的登入 cookie。
 *
 * 同一個 refresh token 用兩次會讓整組登入失效,所以同一分頁共用一次更新,不同分頁用鎖排隊;
 * 排到時若發現別的分頁在 sentAt(原請求送出的時間)之後已經更新過,就不再更新。
 */
export function refreshSession(sentAt: number): Promise<void> {
  refreshing ??= withLock(() => refreshUnlessDone(sentAt)).finally(() => {
    refreshing = null;
  });
  return refreshing;
}

async function refreshUnlessDone(sentAt: number): Promise<void> {
  if (Number(localStorage.getItem(REFRESHED_AT_KEY)) >= sentAt) return;

  // 不用 BaseService:它的攔截器收到 401 會再呼叫這裡。
  await axios.post(`${appConfig.apiBaseUrl}/auth/refresh`, null, {
    withCredentials: true,
    timeout: 15000,
  });
  localStorage.setItem(REFRESHED_AT_KEY, String(Date.now()));
}

// 瀏覽器只在 https 和 localhost 提供 navigator.locks,登入 cookie 也只在這些地方有效。
async function withLock(callback: () => Promise<void>): Promise<void> {
  if (!navigator.locks) return callback();
  await navigator.locks.request(LOCK_NAME, callback);
}
