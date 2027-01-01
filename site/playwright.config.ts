import { defineConfig } from '@playwright/test';

// E2E_PORT when something else (another project's preview) already holds 4173.
const PORT = Number(process.env.E2E_PORT ?? 4173);

export default defineConfig({
	testDir: 'e2e',
	testMatch: '**/*.e2e.{ts,js}',
	use: {
		baseURL: `http://localhost:${PORT}`,
		// Optional: a Chromium already on the machine (e.g. a sandbox without `playwright install`).
		launchOptions: process.env.PW_CHROMIUM_PATH
			? { executablePath: process.env.PW_CHROMIUM_PATH }
			: {}
	},
	// The production build, served by the local Workers runtime exactly as Cloudflare will.
	webServer: {
		command: `npm run build && npx wrangler dev .svelte-kit/cloudflare/_worker.js --port ${PORT}`,
		url: `http://localhost:${PORT}`,
		timeout: 180_000,
		reuseExistingServer: !process.env.CI
	}
});
