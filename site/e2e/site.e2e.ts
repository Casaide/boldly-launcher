import { expect, test } from '@playwright/test';
import { SCREENS } from './screens';

test('home leads with the headline and gets you Boldly', async ({ page }) => {
	await page.goto('/');
	await expect(page.getByRole('heading', { level: 1 })).toHaveText(
		'The last home screen you’ll install.'
	);
	const add = page.getByRole('link', { name: 'Add Boldly to Obtainium' });
	await expect(add).toHaveAttribute('href', /^https:\/\/apps\.obtainium\.imranr\.dev\//);
	await expect(page.getByRole('link', { name: 'Get it on Google Play' })).toHaveAttribute(
		'href',
		'https://play.google.com/store/apps/details?id=casa.cassidy.boldly'
	);
	await expect(page.locator('body')).not.toContainText(/ekho/i);
});

test('BoldlyOS says it is coming soon', async ({ page }) => {
	await page.goto('/os');
	await expect(page.getByText('Coming soon')).toBeVisible();
});

test('the docs link to each other and to nowhere missing', async ({ page, request }) => {
	for (const screen of SCREENS.filter((s) => s.path.startsWith('/docs/'))) {
		await page.goto(screen.path);
		const hrefs = await page.$$eval('main a[href^="/"]', (as) =>
			as.map((a) => (a as HTMLAnchorElement).getAttribute('href') ?? '')
		);
		for (const href of new Set(hrefs.map((h) => h.split('#')[0]))) {
			expect((await request.get(href)).status(), `${screen.path} → ${href}`).toBe(200);
		}
	}
});

test('every image loads', async ({ page }) => {
	for (const path of ['/', '/gallery', '/docs/cookbook']) {
		await page.goto(path);
		const broken = await page.$$eval('img', async (imgs) => {
			await Promise.all(
				imgs.map((i) => {
					i.loading = 'eager';
					return i.decode().catch(() => undefined);
				})
			);
			return imgs.filter((i) => i.naturalWidth === 0).map((i) => i.src);
		});
		expect(broken, path).toEqual([]);
	}
});

test('loads nothing from other sites', async ({ page }) => {
	const outside: string[] = [];
	page.on('request', (r) => {
		if (!r.url().startsWith('http://localhost')) outside.push(r.url());
	});
	for (const path of ['/', '/gallery', '/os']) {
		await page.goto(path);
		await page.waitForLoadState('networkidle');
	}
	expect(outside).toEqual([]);
});
