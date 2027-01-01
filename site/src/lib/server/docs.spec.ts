import { describe, expect, it } from 'vitest';
import { highlight } from '#lib/highlight.js';
import { DOC_BLURBS, DOC_GROUPS, DOC_ORDER, docPage, searchIndex } from './docs.ts';

describe('docs', () => {
	for (const name of DOC_ORDER) {
		it(`${name} renders with no Markdown left over`, () => {
			const page = docPage(name);
			expect(page.title).not.toBe('');
			expect(page.description.length).toBeGreaterThan(20);
			const text = page.html.replace(/<pre[\s\S]*?<\/pre>|<code>[\s\S]*?<\/code>/g, '');
			expect(text).not.toMatch(/\*\*|```|^#{1,6}\s|\]\(/m);
			expect(page.html.match(/<h1[\s>]/g)).toHaveLength(1);
		});
	}

	it('puts every doc in one group, with a line on what it is for', () => {
		expect(DOC_GROUPS.flatMap((g) => g.docs).sort()).toEqual([...DOC_ORDER].sort());
		for (const name of DOC_ORDER) expect(DOC_BLURBS[name]?.length).toBeGreaterThan(10);
	});

	it('makes the cookbook contents into cards, one for each recipe', () => {
		const page = docPage('cookbook');
		const cards = page.html.match(/<a class="recipe" href="#[^"]+">/g) ?? [];
		expect(cards.length).toBe(page.toc.length);
		expect(page.html.match(/<section>/g)?.length).toBe(page.toc.length);
	});

	it('finds every section in the search index', () => {
		const index = searchIndex();
		for (const name of DOC_ORDER)
			expect(index.filter((e) => e.doc === name).length).toBe(docPage(name).toc.length + 1);
	});
});

describe('highlight', () => {
	it('colours CUE, routines and shell, and leaves other code plain', () => {
		expect(highlight('label: "Codes" // the menu', 'cue')).toBe(
			'<span class="p">label</span>: <span class="s">&quot;Codes&quot;</span> <span class="c">// the menu</span>'
		);
		expect(highlight('flow.if $b.level < 20 once {', 'subroutine')).toBe(
			'<span class="f">flow.if</span> <span class="v">$b.level</span> &lt; <span class="n">20</span> <span class="k">once</span> {'
		);
		expect(highlight('boldly --json battery.get # x', 'sh')).toBe(
			'<span class="f">boldly</span> <span class="k">--json</span> battery.get <span class="c"># x</span>'
		);
		expect(highlight('<b>', 'mermaid')).toBe('&lt;b&gt;');
	});
});
