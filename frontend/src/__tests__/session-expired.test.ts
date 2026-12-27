import { http, HttpResponse } from "msw";
import { AxiosError, AxiosHeaders, type InternalAxiosRequestConfig } from "axios";
import { server } from "@/mocks/server";
import BaseService from "@/lib/base-service";
import { appConfig } from "@/configs/app.config";
import { leaveForLogin } from "@/lib/session-expired";

jest.mock("@/lib/session-expired", () => ({ leaveForLogin: jest.fn() }));

function respondWith(status: number) {
  return (config: InternalAxiosRequestConfig) =>
    Promise.reject(
      new AxiosError("failed", undefined, config, undefined, {
        status,
        statusText: "",
        data: {},
        headers: {},
        config: { ...config, headers: new AxiosHeaders() },
      }),
    );
}

afterEach(() => {
  jest.mocked(leaveForLogin).mockClear();
  window.history.pushState({}, "", "/");
});

describe("a 401 from the backend", () => {
  it("ends the session instead of only opening the login page", async () => {
    server.use(http.post("/api/auth/refresh", () => new HttpResponse(null, { status: 401 })));

    await expect(BaseService.get("/requests", { adapter: respondWith(401) })).rejects.toBeInstanceOf(AxiosError);

    expect(leaveForLogin).toHaveBeenCalledTimes(1);
  });

  it("stays on the login page when the password is wrong", async () => {
    window.history.pushState({}, "", appConfig.routes.login);

    await expect(BaseService.post("/auth/login", {}, { adapter: respondWith(401) })).rejects.toBeInstanceOf(AxiosError);

    expect(leaveForLogin).not.toHaveBeenCalled();
  });
});
