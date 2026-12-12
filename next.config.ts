import type { NextConfig } from "next";

// GitHub Pages serves this site at https://khurram00964.github.io/Extensions/
// → basePath must be "/Extensions" (EXACTLY the repo name — Pages paths are
// case-sensitive) so static assets (_next/*) resolve correctly.
// Static export (output: "export") produces a fully static site in ./out/.
const nextConfig: NextConfig = {
  output: "export",
  basePath: "/Extensions",
  assetPrefix: "/Extensions/",
  images: {
    unoptimized: true, // required for static export
  },
  typescript: {
    ignoreBuildErrors: true,
  },
  eslint: {
    ignoreDuringBuilds: true,
  },
  reactStrictMode: false,
  trailingSlash: true, // GitHub Pages-friendly URLs
};

export default nextConfig;
