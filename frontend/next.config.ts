import type { NextConfig } from "next";
import createNextIntlPlugin from "next-intl/plugin";

const withNextIntl = createNextIntlPlugin("./src/i18n/request.ts");

const nextConfig: NextConfig = {
  // Emits .next/standalone with only the traced runtime dependencies, so the
  // container ships a server bundle instead of the whole node_modules tree.
  output: "standalone",
  reactCompiler: true,
  devIndicators: false,
  async rewrites() {
    // In a container "localhost" is the frontend itself, so the backend has to
    // be addressable by name. rewrites() is evaluated when the server starts,
    // which makes this a runtime setting rather than a build-time one: the same
    // image works against any backend. Unset falls back to the local dev port,
    // so `npm run dev` behaves exactly as before.
    const backend = process.env.BACKEND_URL ?? "http://localhost:8081";
    return [
      {
        source: "/api/:path*",
        destination: `${backend}/api/:path*`,
      },
    ];
  },
};

export default withNextIntl(nextConfig);
