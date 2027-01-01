import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import { SCREENS } from './screens';

/** WCAG 2.0, 2.1 and 2.2, levels A and AA. */
const WCAG = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];

for (const viewport of [
	{ name: 'desktop', width: 1280, height: 800 },
	{ name: 'mobile', width: 390, height: 844 }
]) {
	test.describe(`${viewport.name} (${viewport.width}px)`, () => {
		test.use({ viewport: { width: viewport.width, height: viewport.height } });
		for (const screen of SCREENS) {
			test(`${screen.name} meets WCAG 2.2 AA`, async ({ page }) => {
				await page.goto(screen.path);
				const results = await new AxeBuilder({ page }).withTags(WCAG).analyze();
				const summary = results.violations.map(
					(v) => `${v.id}: ${v.help}\n  ${v.nodes.map((n) => n.target.join(' ')).join('\n  ')}`
				);
				expect(summary).toEqual([]);
			});
		}
	});
}

test('every focusable control shows a visible focus ring', async ({ page }) => {
	await page.goto('/');
	for (let i = 0; i < 12; i++) {
		await page.keyboard.press('Tab');
		const outline = await page.evaluate(() => {
			const el = document.activeElement as HTMLElement | null;
			if (!el || el === document.body) return null;
			const style = getComputedStyle(el);
			return { tag: el.tagName, width: parseFloat(style.outlineWidth), style: style.outlineStyle };
		});
		if (!outline) continue;
		expect(outline.style, `${outline.tag} outline`).not.toBe('none');
		expect(outline.width, `${outline.tag} outline width`).toBeGreaterThanOrEqual(2);
	}
});
