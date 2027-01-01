import { describe, expect, it } from 'vitest';
import { DOC_ORDER, docPage } from './docs.ts';

describe('docs', () => {
	for (const name of ['', ...DOC_ORDER]) {
		it(`${name || 'index'} renders with no Markdown left over`, () => {
			const page = docPage(name);
			expect(page.title).not.toBe('');
			expect(page.description.length).toBeGreaterThan(20);
			const text = page.html.replace(/<pre[\s\S]*?<\/pre>|<code>[\s\S]*?<\/code>/g, '');
			expect(text).not.toMatch(/\*\*|```|^#{1,6}\s|\]\(/m);
			expect(page.html.match(/<h1[\s>]/g)).toHaveLength(1);
		});
	}
});
