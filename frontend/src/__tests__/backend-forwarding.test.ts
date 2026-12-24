/** @jest-environment node */
import http, { type IncomingHttpHeaders } from "node:http";
import type { AddressInfo } from "node:net";
import { NextRequest } from "next/server";
import { server as mswServer } from "@/mocks/server";
import { GET, PATCH, POST } from "@/app/api/[...path]/route";

type ReceivedRequest = { method?: string; url?: string; headers: IncomingHttpHeaders; body: string };

const originalBackendUrl = process.env.BACKEND_URL;
let received: ReceivedRequest;
let backend: http.Server;

beforeAll(async () => {
  // These tests talk to a real HTTP server.
  mswServer.close();
  backend = http.createServer(async (request, response) => {
    let body = "";
    for await (const chunk of request) body += chunk;
    received = { method: request.method, url: request.url, headers: request.headers, body };

    if (request.url === "/api/requests/7/cancel") {
      response.writeHead(204).end();
    } else if (request.url === "/api/auth/login") {
      response
        .writeHead(200, {
          "Content-Type": "application/json",
          "Set-Cookie": ["workflow-token=a; Path=/; HttpOnly", "workflow-refresh-token=b; Path=/; HttpOnly"],
        })
        .end('{"name":"黃雅婷"}');
    } else {
      response.writeHead(400, { "Content-Type": "application/json" }).end('{"code":"BAD_REQUEST"}');
    }
  });
  await new Promise<void>((resolve) => backend.listen(0, "127.0.0.1", resolve));
});

afterAll(() => new Promise((resolve) => backend.close(resolve)));

beforeEach(() => {
  process.env.BACKEND_URL = `http://127.0.0.1:${(backend.address() as AddressInfo).port}`;
});

afterEach(() => {
  if (originalBackendUrl === undefined) delete process.env.BACKEND_URL;
  else process.env.BACKEND_URL = originalBackendUrl;
});

function apiRequest(path: string, init?: ConstructorParameters<typeof NextRequest>[1]) {
  return new NextRequest(`http://app.example.com${path}`, init);
}

describe("forwarding /api to the backend", () => {
  it("passes on the method, query, cookies and body", async () => {
    await POST(
      apiRequest("/api/auth/login?name=%E9%BB%83&page=2", {
        method: "POST",
        headers: { "Content-Type": "application/json", Cookie: "workflow-token=x", "Accept-Language": "zh-TW" },
        body: '{"email":"a@example.com"}',
      }),
    );

    expect(received.method).toBe("POST");
    expect(received.url).toBe("/api/auth/login?name=%E9%BB%83&page=2");
    expect(received.body).toBe('{"email":"a@example.com"}');
    expect(received.headers).toMatchObject({
      "content-type": "application/json",
      cookie: "workflow-token=x",
      "accept-language": "zh-TW",
    });
  });

  it("returns the body and every cookie the backend sets", async () => {
    const response = await POST(apiRequest("/api/auth/login", { method: "POST", body: "{}" }));

    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ name: "黃雅婷" });
    expect(response.headers.getSetCookie()).toEqual([
      "workflow-token=a; Path=/; HttpOnly",
      "workflow-refresh-token=b; Path=/; HttpOnly",
    ]);
  });

  it("passes on responses without a body and error responses", async () => {
    const cancelled = await PATCH(apiRequest("/api/requests/7/cancel", { method: "PATCH" }));
    expect(cancelled.status).toBe(204);

    const failed = await GET(apiRequest("/api/requests?page=-1"));
    expect(failed.status).toBe(400);
    expect(await failed.json()).toEqual({ code: "BAD_REQUEST" });
  });

  it("never tells the browser where the backend is", async () => {
    const backendUrl = process.env.BACKEND_URL as string;
    const answered = await GET(apiRequest("/api/requests"));
    process.env.BACKEND_URL = "http://127.0.0.1:1";
    const unreachable = await GET(apiRequest("/api/requests"));

    expect(JSON.stringify([...answered.headers])).not.toContain(backendUrl);
    expect(unreachable.status).toBe(502);
    expect(await unreachable.text()).not.toContain("127.0.0.1");
  });
});
