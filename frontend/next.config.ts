import type { NextConfig } from "next";
import createNextIntlPlugin from "next-intl/plugin";

const withNextIntl = createNextIntlPlugin("./src/i18n/request.ts");

const nextConfig: NextConfig = {
  // Emits .next/standalone with only the traced runtime dependencies, so the
  // container ships a server bundle instead of the whole node_modules tree.
  output: "standalone",
  reactCompiler: true,
  devIndicators: false,
};

export default withNextIntl(nextConfig);
