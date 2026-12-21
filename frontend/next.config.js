const { PHASE_DEVELOPMENT_SERVER } = require('next/constants');

module.exports = (phase) => {
/** @type {import('next').NextConfig} */
const nextConfig = {
  // `next dev` uses its own folder so a running dev server never locks the
  // files `npm run build` (and the Maven build) needs in .next/
  distDir: phase === PHASE_DEVELOPMENT_SERVER ? '.next-dev' : '.next',
  output: 'export',
  trailingSlash: true,
  images: {
    unoptimized: true,
    remotePatterns: [
      { protocol: 'https', hostname: 'uploads.tailoredprecisely.com' },
    ],
  },
  // When running in dev, proxy API calls to Spring Boot
  async rewrites() {
    if (process.env.NODE_ENV === 'development') {
      return [
        {
          source: '/api/:path*',
          destination: 'http://localhost:8080/api/:path*',
        },
      ];
    }
    return [];
  },
};

return nextConfig;
};
