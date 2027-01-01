// Renders scripts/og-card.html to static/og/card.jpg with the preinstalled Chromium.
import { chromium } from '@playwright/test';
import { fileURLToPath } from 'node:url';

// PW_CHROMIUM_PATH: a Chromium already on the machine.
const browser = await chromium.launch(
	process.env.PW_CHROMIUM_PATH ? { executablePath: process.env.PW_CHROMIUM_PATH } : {}
);
const page = await browser.newPage({ viewport: { width: 1200, height: 630 } });
await page.goto(new URL('./og-card.html', import.meta.url).href);
await page.evaluate(() => document.fonts.ready);
await page.screenshot({
	path: fileURLToPath(new URL('../static/og/card.jpg', import.meta.url)),
	quality: 85
});
await browser.close();
