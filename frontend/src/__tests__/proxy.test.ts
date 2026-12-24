/** @jest-environment node */
import { NextRequest } from "next/server";
import { unstable_doesMiddlewareMatch } from "next/experimental/testing/server";
import { appConfig } from "@/configs/app.config";
import proxy, { config } from "@/proxy";

jest.mock("next-intl/middleware", () => () => () => new Response("page"));

function send(path: string, cookie?: string) {
  return proxy(new NextRequest(`http://app.example.com${path}`, { headers: cookie ? { cookie } : {} }));
}

describe("proxy", () => {
  it("sends visitors without a session to the login page", () => {
    expect(send("/requests").headers.get("location")).toBe("http://app.example.com/login");
  });

  it("sends signed-in visitors away from the login page", () => {
    expect(send("/login", "workflow-token=x").headers.get("location")).toBe("http://app.example.com/");
  });

  it("drops a session the backend no longer accepts, so the login page can open", () => {
    const response = send(appConfig.routes.sessionExpired, "workflow-token=stale; workflow-refresh-token=stale");

    expect(response.headers.get("location")).toBe("http://app.example.com/login");
    expect(response.headers.getSetCookie()).toEqual([
      expect.stringMatching(/^workflow-token=;.*Path=\/;.*1970/),
      expect.stringMatching(/^workflow-refresh-token=;.*Path=\/;.*1970/),
    ]);
  });

  it.each([
    ["/api/auth/login", false],
    ["/requests", true],
    ["/_next/static/chunk.js", false],
    ["/favicon.ico", false],
  ])("runs for %s: %s", (url, runs) => {
    expect(unstable_doesMiddlewareMatch({ config, nextConfig: {}, url })).toBe(runs);
  });
});
