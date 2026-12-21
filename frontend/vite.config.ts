import react from '@vitejs/plugin-react'
import { configDefaults, defineConfig } from 'vitest/config'

// The backend runs on port 8080 by default (SERVER_PORT overrides it there); BACKEND_URL points the dev proxy elsewhere.
const backendUrl = process.env.BACKEND_URL ?? 'http://localhost:8080'

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      '/api': { target: backendUrl, changeOrigin: false },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    restoreMocks: true,
    // The Playwright specs in e2e/ run against real servers through `npm run e2e`, never inside Vitest.
    exclude: [...configDefaults.exclude, 'e2e/**'],
  },
})
