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

export type DocPage = {
	name: string;
	file: string;
	title: string;
	description: string;
	html: string;
	next: { name: string; title: string } | null;
	/** Every doc, for the list beside the page. */
	nav: { name: string; title: string }[];
};

/** One docs page: '' is the index (docs/README.md). */
export function docPage(name: string): DocPage {
	const file = name ? `${name}.md` : 'README.md';
	const src = doc(name || 'README');
	const { html } = render(src, link);
	// The first paragraph of prose, as plain text, for the page's description.
	const first =
		src
			.split(/\n\s*\n/)
			.map((b) => b.trim())
			.find((b) => b && !/^(#|<|```|\||-|\d+\.)/.test(b))
			?.replace(/\s+/g, ' ')
			.replace(/\[([^\]]*)\]\([^)]*\)/g, '$1')
			.replace(/[*`]/g, '') ?? '';
	const i = DOC_ORDER.indexOf(name as (typeof DOC_ORDER)[number]);
	const nextName = name === '' ? DOC_ORDER[0] : DOC_ORDER[i + 1];
	return {
		name,
		file,
		title: name ? titleOf(src) : 'Docs',
		description: first.length > 160 ? first.slice(0, first.lastIndexOf(' ', 157)) + '…' : first,
		// The doc's own # title is the page's one <h1>.
		html,
		next: nextName ? { name: nextName, title: DOC_TITLES[nextName] } : null,
		nav: DOC_ORDER.map((n) => ({ name: n, title: DOC_TITLES[n] }))
	};
}
