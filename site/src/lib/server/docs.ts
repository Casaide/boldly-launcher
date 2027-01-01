/** The docs pages: ../docs/*.md, rendered with md.js, in the order people read them. */
import { render } from '#lib/md.js';
import { media } from '#lib/media.ts';
import { REPO } from '#lib/site.ts';
import { doc } from './repo.ts';

export const DOC_ORDER = [
	'start-here',
	'cookbook',
	'folder',
	'changes',
	'capabilities',
	'routines',
	'apps',
	'terminal',
	'agents',
	'faq'
] as const;

const titleOf = (src: string) => {
	const m = src.match(/^#\s+(.*)$/m);
	if (!m) throw new Error('A doc has no # title');
	return m[1].replace(/`/g, '');
};

export const DOC_TITLES: Record<string, string> = Object.fromEntries(
	DOC_ORDER.map((n) => [n, titleOf(doc(n))])
);

/** A link in a doc, made into one for the site: other docs stay here, the rest goes to GitHub. */
function link(href: string, kind: string): string {
	if (/^(https?:|mailto:|#)/.test(href)) return href;
	const [p, hash] = href.split('#');
	const h = hash ? `#${hash}` : '';
	if (kind === 'img' || p.startsWith('media/')) return media(p.replace(/^(\.\/)?media\//, '')) + h;
	const d = p.match(/^(?:\.\/)?([\w-]+)\.md$/);
	if (d) return (d[1] === 'README' ? '/docs' : `/docs/${d[1]}`) + h;
	if (p === '../README.md' && hash === 'get-it') return '/#get-it';
	const path = p.replace(/^\.\.\//, '');
	return `${REPO}/${/\.[a-z]+$/i.test(path) ? 'blob' : 'tree'}/main/${path}${h}`;
}

/** The docs grouped by what people came to do, for the hub and the menu. */
export const DOC_GROUPS: { title: string; docs: (typeof DOC_ORDER)[number][] }[] = [
	{ title: 'Get going', docs: ['start-here', 'faq'] },
	{ title: 'Make things', docs: ['cookbook', 'routines', 'apps', 'capabilities'] },
	{ title: 'How it works', docs: ['folder', 'changes', 'terminal', 'agents'] }
];

/** What each doc is for, from the list in docs/README.md. */
export const DOC_BLURBS: Record<string, string> = Object.fromEntries(
	[...doc('README').matchAll(/^- \[[^\]]+\]\(([\w-]+)\.md\):\s*(.+)$/gm)].map((m) => [
		m[1],
		m[2].replace(/`/g, '').replace(/^./, (c) => c.toUpperCase())
	])
);

type Ref = { name: string; title: string };
export type Menu = { title: string; docs: Ref[] }[];
export const MENU: Menu = DOC_GROUPS.map((g) => ({
	title: g.title,
	docs: g.docs.map((n) => ({ name: n, title: DOC_TITLES[n] }))
}));

export type DocPage = {
	name: string;
	file: string;
	title: string;
	description: string;
	html: string;
	/** The page's sections, for "On this page". */
	toc: { id: string; text: string }[];
	prev: Ref | null;
	next: Ref | null;
	menu: Menu;
};

const plain = (html: string) =>
	html
		.replace(/<a class="anchor"[^>]*>.*?<\/a>/g, '')
		.replace(/<[^>]+>/g, '')
		.replace(/&quot;/g, '"')
		.replace(/&amp;/g, '&')
		.replace(/\s+/g, ' ')
		.trim();

/**
 * Each ## section in its own <section>, and a list of links to them (the contents the doc starts
 * with) made into cards with each section's picture and first quote, so a recipe is easy to spot.
 */
function sections(html: string): string {
	const parts = html.split(/(?=<h2 id=")/);
	const head = parts.shift() ?? '';
	const cards = parts.map((p) => {
		const id = p.match(/^<h2 id="([^"]+)"/)![1];
		const title = plain(p.match(/^<h2[^>]*>(.*?)<\/h2>/)![1]);
		const img = p.match(/<img [^>]*src="([^"]+)"[^>]*>/)?.[1];
		const quote = p.match(/<blockquote>([\s\S]*?)<\/blockquote>/)?.[1];
		return { id, title, img, quote: quote ? plain(quote) : '' };
	});
	const grid = `<div class="recipes">${cards
		.map(
			(c) =>
				`<a class="recipe" href="#${c.id}">${c.img ? `<img src="${c.img}" alt="" loading="lazy">` : ''}<strong>${c.title}</strong>${c.quote ? `<span>${c.quote}</span>` : ''}</a>`
		)
		.join('')}</div>`;
	const ids = new Set(cards.map((c) => c.id));
	const listed = /<ul>((?:<li><a href="#([^"]+)">[^<]*<\/a><\/li>)+)<\/ul>/;
	const m = head.match(listed);
	const intro =
		m && [...m[1].matchAll(/href="#([^"]+)"/g)].every((x) => ids.has(x[1]))
			? head.replace(listed, grid)
			: head;
	return intro + parts.map((p) => `<section>${p}</section>`).join('');
}

/** One docs page. */
export function docPage(name: (typeof DOC_ORDER)[number]): DocPage {
	const file = `${name}.md`;
	const src = doc(name);
	const { html, toc } = render(src, link);
	// The first paragraph of prose, as plain text, for the page's description.
	const first =
		src
			.split(/\n\s*\n/)
			.map((b) => b.trim())
			.find((b) => b && !/^(#|<|```|\||-|\d+\.)/.test(b))
			?.replace(/\s+/g, ' ')
			.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
			.replace(/[*`]/g, '') ?? '';
	const i = DOC_ORDER.indexOf(name);
	const ref = (n: string | undefined) => (n ? { name: n, title: DOC_TITLES[n] } : null);
	return {
		name,
		file,
		title: titleOf(src),
		description: first.length > 160 ? first.slice(0, first.lastIndexOf(' ', 157)) + '…' : first,
		// The doc's own # title is the page's one <h1>.
		html: sections(html),
		toc: toc.map((t) => ({ id: t.id, text: t.text.replace(/\*\*|<[^>]+>/g, '') })),
		prev: ref(DOC_ORDER[i - 1]),
		next: ref(DOC_ORDER[i + 1]),
		menu: MENU
	};
}

/** Every doc and section, for the search on the docs page. */
export function searchIndex() {
	return DOC_ORDER.flatMap((n) => {
		const { toc } = render(doc(n));
		return [
			{ doc: n, id: '', title: DOC_TITLES[n], text: DOC_BLURBS[n] ?? '' },
			...toc.map((t) => ({
				doc: n,
				id: t.id,
				title: t.text.replace(/\*\*|<[^>]+>/g, ''),
				text: DOC_TITLES[n]
			}))
		];
	});
}
