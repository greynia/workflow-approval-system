import axios, { isAxiosError, type AxiosError, type AxiosInstance } from "axios";
import { appConfig } from "@/configs/app.config";
import {
  HEADER_ACCEPT_LANGUAGE,
  HEADER_MOCK_EMPLOYEE_ID,
  HEADER_REQUEST_ID,
  HTTP_STATUS,
  LOCALE_COOKIE,
} from "@/constants/app.constant";
import { routing } from "@/i18n/routing";
import { useAuthStore } from "@/stores/auth-store";
import { useToastStore } from "@/stores/toast-store";
import type { ApiErrorResponse } from "@/types/common";
import { getVanillaTranslator } from "./i18n-vanilla";
import { leaveForLogin } from "./session-expired";
import { refreshSession } from "./session-refresh";
import {
  clearMockSession,
  isMockApiEnabled,
  readMockEmployeeIdFromDocumentCookie,
} from "./mock-api";

declare module "axios" {
  interface InternalAxiosRequestConfig {
    /** 請求送出的時間,用來判斷登入在那之後是否已經更新過。 */
    sentAt?: number;
    /** 更新登入後重送的請求;再收到 401 就不再更新。 */
    isRetry?: boolean;
  }
}

function readLocaleCookie(): string {
  if (typeof document === "undefined") return routing.defaultLocale;
  const match = document.cookie.match(
    new RegExp(`(?:^|; )${LOCALE_COOKIE}=([^;]*)`)
  );
  return match ? decodeURIComponent(match[1]) : routing.defaultLocale;
}

function generateRequestId(): string {
  if (typeof crypto !== "undefined" && "randomUUID" in crypto) {
    return crypto.randomUUID();
  }
  return `${Date.now()}-${Math.random().toString(36).slice(2)}`;
}

const BaseService: AxiosInstance = axios.create({
  baseURL: appConfig.apiBaseUrl,
  withCredentials: true,
  timeout: 15000,
});

BaseService.interceptors.request.use((config) => {
  config.sentAt = Date.now();
  config.headers.set(HEADER_ACCEPT_LANGUAGE, readLocaleCookie());
  config.headers.set(HEADER_REQUEST_ID, generateRequestId());

  if (isMockApiEnabled()) {
    const employeeId = readMockEmployeeIdFromDocumentCookie();

    if (employeeId) {
      config.headers.set(HEADER_MOCK_EMPLOYEE_ID, String(employeeId));
    } else {
      config.headers.delete(HEADER_MOCK_EMPLOYEE_ID);
    }
  }

  return config;
});

function isLoginPage(): boolean {
  return (
    typeof window !== "undefined" &&
    window.location.pathname.endsWith(appConfig.routes.login)
  );
}

function handleFailure(error: AxiosError): void {
  const status = error.response?.status;
  const isNetworkError = !error.response;

  if (status === HTTP_STATUS.UNAUTHORIZED && !isLoginPage()) {
    clearMockSession();
    useAuthStore.getState().clearUser();
    leaveForLogin();
  } else if (status === HTTP_STATUS.FORBIDDEN) {
    const t = getVanillaTranslator("Common.Notification");
    useToastStore.getState().error(t("Forbidden"));
  } else if (isNetworkError) {
    const t = getVanillaTranslator("Common.Notification");
    useToastStore.getState().error(t("NetworkError"));
  } else if (status && status >= HTTP_STATUS.INTERNAL_SERVER_ERROR) {
    const t = getVanillaTranslator("Common.Notification");
    useToastStore.getState().error(t("ServerError"));
  }
}

function canRenewSession(error: AxiosError): boolean {
  return (
    error.response?.status === HTTP_STATUS.UNAUTHORIZED &&
    !error.config?.isRetry &&
    !isLoginPage() &&
    !isMockApiEnabled()
  );
}

BaseService.interceptors.response.use(
  (response) => response,
  async (error: unknown) => {
    if (!isAxiosError<ApiErrorResponse>(error)) {
      return Promise.reject(error);
    }

    const { config } = error;
    if (!config || !canRenewSession(error)) {
      handleFailure(error);
      return Promise.reject(error);
    }

    try {
      await refreshSession(config.sentAt ?? Date.now());
    } catch (refreshError) {
      if (isAxiosError(refreshError)) handleFailure(refreshError);
      return Promise.reject(refreshError);
    }
    config.isRetry = true;
    return BaseService.request(config);
  }
);

export default BaseService;
