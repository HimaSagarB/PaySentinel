import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "./tests/e2e",
  timeout: 60000, retries: 0,
  workers: 1,
  use: { baseURL: "http://127.0.0.1:5173", browserName: "chromium", video: process.env.RECORD_DEMO ? "on" : "off", trace: "retain-on-failure" },
  webServer: process.env.OFFLINE_URL?.startsWith("file:") ? undefined : {
    command: "npm run dev -- --port 5173 --strictPort",
    url: "http://127.0.0.1:5173",
    reuseExistingServer: true,
    timeout: 30000,
  },
});
