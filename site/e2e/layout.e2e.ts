import { expect, test } from '@playwright/test';
import { layoutProblems } from './layout';
import { SCREENS, WIDTHS } from './screens';

for (const width of WIDTHS) {
	test.describe(`${width}px`, () => {
		test.use({ viewport: { width, height: width >= 1024 ? 900 : 800 } });
		for (const screen of SCREENS) {
			test(`${screen.name}: nothing cut off`, async ({ page }) => {
				await page.goto(screen.path);
				await page.evaluate(() => document.fonts.ready);
				expect(await layoutProblems(page)).toEqual([]);
			});
		}
	});
}
