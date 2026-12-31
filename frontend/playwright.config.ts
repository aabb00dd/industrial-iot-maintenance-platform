import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 50_000,
  use: {
    baseURL: 'http://localhost:3000',
    headless: true,
    actionTimeout: 12_000,
    launchOptions: { executablePath: process.env.CHROMIUM_PATH },
  },
})
