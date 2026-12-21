import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { defineConfig, devices } from '@playwright/test'

/*
 * End-to-end tests against the real backend (dev profile, compose PostgreSQL) and the Vite dev server.
 *
 * Both servers are started by Playwright unless something already answers on their address (then that one is reused).
 * Ports default to the documented ones; on a machine where they are taken set E2E_BACKEND_PORT / E2E_FRONTEND_PORT.
 * The backend reads its database from DB_URL (default jdbc:postgresql://localhost:5432/carrepair), which is passed on
 * unchanged, and signs the bootstrap admin in with E2E_ADMIN_USERNAME / E2E_ADMIN_PASSWORD (dev defaults).
 */
const backendPort = process.env.E2E_BACKEND_PORT ?? '8080'
const frontendPort = process.env.E2E_FRONTEND_PORT ?? '5173'
const backendUrl = `http://localhost:${backendPort}`
const frontendUrl = `http://localhost:${frontendPort}`
const repositoryRoot = fileURLToPath(new URL('..', import.meta.url))
const mavenWrapper = path.join(repositoryRoot, process.platform === 'win32' ? 'mvnw.cmd' : 'mvnw')

export default defineConfig({
  testDir: './e2e',
  // The scenarios share one database and are long user journeys; run them one after another.
  fullyParallel: false,
  workers: 1,
  retries: 0,
  forbidOnly: process.env.CI !== undefined,
  timeout: 180_000,
  expect: { timeout: 15_000 },
  reporter: [['list']],
  outputDir: './test-results',
  use: {
    baseURL: frontendUrl,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: [
    {
      command: `"${mavenWrapper}" spring-boot:run -Dspring-boot.run.profiles=dev`,
      cwd: repositoryRoot,
      url: `${backendUrl}/actuator/health`,
      env: { SERVER_PORT: backendPort },
      reuseExistingServer: true,
      timeout: 300_000,
      stdout: 'ignore',
      stderr: 'pipe',
    },
    {
      command: `npm run dev -- --port ${frontendPort} --strictPort`,
      url: frontendUrl,
      env: { BACKEND_URL: backendUrl },
      reuseExistingServer: true,
      timeout: 60_000,
    },
  ],
})
