import { defineConfig } from 'vitest/config';

// where `npm run dev` proxies /api to: the workbench, started with its printed link opened once in this browser
const workbench = process.env['WORKBENCH_URL'] ?? 'http://127.0.0.1:8100';

export default defineConfig({
  build: {
    // into the jar of this module, which Spring Boot serves from META-INF/resources
    outDir: 'target/classes/META-INF/resources',
    emptyOutDir: true,
    target: 'es2022',
    sourcemap: false,
    cssCodeSplit: false,
    // no inline script: the page's CSP allows files of its own origin only (ADR-0031)
    modulePreload: { polyfill: false },
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      // Host and Origin are the workbench's own, so its checks stay as strict in development as in production
      '/api': { target: workbench, changeOrigin: true, headers: { Origin: workbench } },
    },
  },
  test: {
    environment: 'jsdom',
    include: ['test/**/*.test.ts'],
  },
});
