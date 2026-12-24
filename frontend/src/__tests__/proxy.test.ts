/** @jest-environment node */
import { NextRequest } from "next/server";
import { getRewrittenUrl, unstable_doesMiddlewareMatch } from "next/experimental/testing/server";
import proxy, { config } from "@/proxy";

jest.mock("next-intl/middleware", () => () => () => new Response("page"));

const originalBackendUrl = process.env.BACKEND_URL;

afterEach(() => {
  if (originalBackendUrl === undefined) delete process.env.BACKEND_URL;
  else process.env.BACKEND_URL = originalBackendUrl;
});

function send(path: string) {
  return proxy(new NextRequest(`http://app.example.com${path}`));
}

describe("proxy", () => {
  it("forwards API calls to the BACKEND_URL set when the server runs", () => {
    process.env.BACKEND_URL = "http://backend:8081";
    expect(getRewrittenUrl(send("/api/auth/login"))).toBe("http://backend:8081/api/auth/login");

    process.env.BACKEND_URL = "https://other.example.com";
    expect(getRewrittenUrl(send("/api/requests?name=%E9%BB%83&page=2"))).toBe(
      "https://other.example.com/api/requests?name=%E9%BB%83&page=2",
    );
  });

  it("falls back to the local backend for npm run dev", () => {
    delete process.env.BACKEND_URL;

    expect(getRewrittenUrl(send("/api/auth/me"))).toBe("http://localhost:8081/api/auth/me");
  });

  it("still sends visitors without a session to the login page", () => {
    expect(send("/requests").headers.get("location")).toBe("http://app.example.com/login");
  });

  it.each([
    ["/api/auth/login", true],
    ["/requests", true],
    ["/_next/static/chunk.js", false],
    ["/favicon.ico", false],
  ])("runs for %s: %s", (url, runs) => {
    expect(unstable_doesMiddlewareMatch({ config, nextConfig: {}, url })).toBe(runs);
  });
});
