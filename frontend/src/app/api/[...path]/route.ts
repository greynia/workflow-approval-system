import type { NextRequest } from "next/server";

// 這些 header 只屬於單一段連線,不能原樣轉給下一段。
const CONNECTION_HEADERS = [
  "connection",
  "expect",
  "host",
  "keep-alive",
  "proxy-connection",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
];

/**
 * 把 /api 的請求轉給後端。後端位址在每次請求時讀取,所以同一個 image 啟動時給不同的 BACKEND_URL
 * 就能接不同的後端;沒設定時用本機開發的 port。
 *
 * 不用 proxy.ts 的 NextResponse.rewrite():它會把後端位址放進 x-middleware-rewrite 回給瀏覽器。
 * API 的登入檢查由後端負責。
 */
async function forwardToBackend(request: NextRequest): Promise<Response> {
  const backendUrl = process.env.BACKEND_URL || "http://localhost:8081";
  const { pathname, search } = request.nextUrl;

  const init: RequestInit & { duplex: "half" } = {
    method: request.method,
    headers: withoutHeaders(request.headers, [...CONNECTION_HEADERS, "content-length"]),
    body: request.body,
    duplex: "half",
    redirect: "manual",
    cache: "no-store",
    signal: request.signal,
  };

  let response: Response;
  try {
    response = await fetch(new URL(`${pathname}${search}`, backendUrl), init);
  } catch (error) {
    console.error("Backend request failed", error);
    return Response.json({ code: "BAD_GATEWAY", message: "Backend is unavailable" }, { status: 502 });
  }

  return new Response(response.body, {
    status: response.status,
    // fetch 已經解壓縮,原本的編碼和長度不再正確。
    headers: withoutHeaders(response.headers, [...CONNECTION_HEADERS, "content-encoding", "content-length"]),
  });
}

function withoutHeaders(source: Headers, names: string[]): Headers {
  const headers = new Headers(source);
  names.forEach((name) => headers.delete(name));
  return headers;
}

export {
  forwardToBackend as GET,
  forwardToBackend as HEAD,
  forwardToBackend as POST,
  forwardToBackend as PUT,
  forwardToBackend as PATCH,
  forwardToBackend as DELETE,
  forwardToBackend as OPTIONS,
};
