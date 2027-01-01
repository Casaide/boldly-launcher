import type { Page } from '@playwright/test';

/**
 * "Nothing cut off" (Casaide/web-playbook docs/mobile.md): no page-level sideways scroll, no
 * visible element past the viewport edge (content inside deliberately scrollable containers, such as
 * the strip of looks, excepted), and nothing clipping its content without an ellipsis.
 */
export const layoutProblems = (page: Page) =>
	page.evaluate(() => {
		const vw = document.documentElement.clientWidth;
		const problems: string[] = [];
		const describe = (el: Element) => {
			const cls =
				typeof el.className === 'string'
					? '.' + el.className.trim().split(/\s+/).slice(0, 3).join('.')
					: '';
			const text = (el.textContent ?? '').trim().replace(/\s+/g, ' ').slice(0, 40);
			return `<${el.tagName.toLowerCase()}${cls}> "${text}"`;
		};
		const visible = (el: Element) => {
			const s = getComputedStyle(el);
			if (s.visibility === 'hidden' || s.display === 'none' || s.opacity === '0') return false;
			if (s.position === 'absolute' && (s.clip !== 'auto' || s.clipPath !== 'none')) return false;
			const r = el.getBoundingClientRect();
			return r.width > 1 && r.height > 1;
		};
		const insideScroller = (el: Element) => {
			for (let p = el.parentElement; p; p = p.parentElement) {
				const o = getComputedStyle(p).overflowX;
				if (o === 'auto' || o === 'scroll') return true;
			}
			return false;
		};
		if (document.documentElement.scrollWidth > vw + 1) {
			problems.push(
				`page scrolls horizontally: ${document.documentElement.scrollWidth}px wide in a ${vw}px viewport`
			);
		}
		for (const el of document.body.querySelectorAll('*')) {
			if (!visible(el) || insideScroller(el)) continue;
			const r = el.getBoundingClientRect();
			if (r.right > vw + 1 || r.left < -1) {
				problems.push(
					`off-screen (${Math.round(r.left)}–${Math.round(r.right)}px): ${describe(el)}`
				);
			}
			const s = getComputedStyle(el);
			const clips = s.overflowX === 'hidden' || s.overflowX === 'clip';
			if (
				clips &&
				el.scrollWidth > el.clientWidth + 1 &&
				s.textOverflow !== 'ellipsis' &&
				!['IMG', 'VIDEO'].includes(el.tagName)
			) {
				problems.push(
					`clipped content (${el.scrollWidth}px in ${el.clientWidth}px): ${describe(el)}`
				);
			}
		}
		return [...new Set(problems)];
	});
