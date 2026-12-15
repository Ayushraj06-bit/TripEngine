import { fileURLToPath } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// Where the dev server sends API and WebSocket traffic: the one-command demo's load balancer by
// default, or a backend started on its own.
const backend = process.env.BACKEND_URL ?? 'http://localhost:8080';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  server: {
    port: 5173,
    // Same-origin in the browser, so no CORS in development.
    proxy: {
      '/api': { target: backend, changeOrigin: true },
      '/v3/api-docs': { target: backend, changeOrigin: true },
      // The demo's test payment gateway: its "payment page" is the backend's own endpoint.
      '/mock-gateway': { target: backend, changeOrigin: true },
      '/ws': {
        target: backend.replace(/^http/, 'ws'),
        ws: true,
        changeOrigin: true,
        // The backend accepts WebSocket handshakes from its own origin only. The browser sends
        // the dev server's, so the proxy presents the backend's instead - no backend change.
        configure: (proxy) => {
          proxy.on('proxyReqWs', (request) => request.setHeader('origin', backend));
        },
      },
    },
  },
  test: {
    environment: 'jsdom',
    // A process per test file. vmThreads was twice as fast here, but now and then let a request
    // past MSW to the real network: a suite that is sometimes wrong is not worth the seconds.
    pool: 'forks',
    // A process per core starves a laptop of memory: some never start, and screens load too late.
    ...(process.env.CI ? {} : { maxWorkers: 4 }),
    // Longer than the wait for one element (src/test/setup.ts), so that can say what it missed.
    testTimeout: 15_000,
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
    // Clock times read the same on a laptop in Bengaluru and a CI runner in UTC: set for each
    // test file's own process, which forks gives it.
    env: { TZ: 'Asia/Kolkata' },
  },
});
