import { http, HttpResponse } from "msw";
import { server } from "@/mocks/server";
import BaseService from "@/lib/base-service";
import { leaveForLogin } from "@/lib/session-expired";

jest.mock("@/lib/session-expired", () => ({ leaveForLogin: jest.fn() }));

// next-intl is replaced in tests, without the translator that the error toasts use.
jest.mock("@/lib/i18n-vanilla", () => ({ getVanillaTranslator: () => (key: string) => key }));

const refreshed = jest.fn();
let signedIn: boolean;

/** The backend: /requests needs a valid access token, and a successful refresh provides one. */
function serve(refreshStatus: number) {
  server.use(
    http.get("/api/requests", () =>
      signedIn ? HttpResponse.json({ items: [] }) : new HttpResponse(null, { status: 401 }),
    ),
    http.post("/api/requests", async ({ request }) =>
      signedIn ? HttpResponse.json(await request.json()) : new HttpResponse(null, { status: 401 }),
    ),
    http.post("/api/auth/refresh", () => {
      refreshed();
      signedIn = refreshStatus === 200;
      return new HttpResponse(null, { status: refreshStatus });
    }),
  );
}

beforeEach(() => {
  signedIn = false;
  localStorage.clear();
});

afterEach(() => {
  refreshed.mockClear();
  jest.mocked(leaveForLogin).mockClear();
  Reflect.deleteProperty(navigator, "locks");
});

describe("an access token that has expired", () => {
  it("is renewed, and the request is sent again with its body", async () => {
    serve(200);

    const response = await BaseService.post("/requests", { reason: "家庭旅遊" });

    expect(response.data).toEqual({ reason: "家庭旅遊" });
    expect(refreshed).toHaveBeenCalledTimes(1);
    expect(leaveForLogin).not.toHaveBeenCalled();
  });

  // Using a refresh token twice ends the whole session.
  it("is renewed once for requests that fail together", async () => {
    serve(200);

    await Promise.all([BaseService.get("/requests"), BaseService.get("/requests"), BaseService.get("/requests")]);

    expect(refreshed).toHaveBeenCalledTimes(1);
  });

  it("is not renewed again when another tab did so in the meantime", async () => {
    serve(200);
    const request = jest.fn(async (_name: string, callback: () => Promise<void>) => {
      // The other tab held the lock until now.
      signedIn = true;
      localStorage.setItem("workflow-session-refreshed-at", String(Date.now()));
      return callback();
    });
    Object.defineProperty(navigator, "locks", { configurable: true, value: { request } });

    const response = await BaseService.get("/requests");

    expect(response.status).toBe(200);
    expect(request).toHaveBeenCalledTimes(1);
    expect(refreshed).not.toHaveBeenCalled();
  });

  it("ends the session when it cannot be renewed", async () => {
    serve(401);

    await expect(BaseService.get("/requests")).rejects.toMatchObject({ response: { status: 401 } });

    expect(refreshed).toHaveBeenCalledTimes(1);
    expect(leaveForLogin).toHaveBeenCalledTimes(1);
  });

  it("does not sign the user out because the backend is briefly unavailable", async () => {
    serve(502);

    await expect(BaseService.get("/requests")).rejects.toMatchObject({ response: { status: 502 } });

    expect(leaveForLogin).not.toHaveBeenCalled();
  });

  it("ends the session when the request is refused even after renewing", async () => {
    serve(200);
    server.use(http.get("/api/requests", () => new HttpResponse(null, { status: 401 })));

    await expect(BaseService.get("/requests")).rejects.toMatchObject({ response: { status: 401 } });

    expect(refreshed).toHaveBeenCalledTimes(1);
    expect(leaveForLogin).toHaveBeenCalledTimes(1);
  });
});
