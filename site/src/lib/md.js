// A small Markdown renderer for the docs in ../docs: headings (with GitHub's
// ids), paragraphs, lists, block quotes, tables, fenced code, inline code,
// links, pictures, bold, italics and the few HTML lines the docs use. It
// covers what the docs need and nothing more; docs.spec.ts fails if a
// page comes out with Markdown left in it.

import { highlight } from './highlight.js';

export const esc = (s) =>
	s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

// GitHub's heading ids: lower case, punctuation dropped, spaces to dashes.
export const slug = (s) =>
	s
		.toLowerCase()
		.replace(/<[^>]+>/g, '')
		.replace(/[^\p{L}\p{N}\s_-]/gu, '')
		.trim()
		.replace(/\s/g, '-');

function inline(s, link) {
	const codes = [];
	s = s.replace(/`([^`]+)`/g, (_, c) => `\uE000${codes.push(c) - 1}\uE000`);
	const keep = [];
	// HTML the docs write inline (<img>, <br>, <b>) goes through untouched.
	s = s.replace(
		/<\/?(?:img|br|b|i|em|strong|kbd|sub|sup)\b[^>]*>/g,
		(t) => `\uE001${keep.push(t) - 1}\uE001`
	);
	s = esc(s);
	s = s.replace(
		/!\[([^\]]*)\]\(([^)\s]+)\)/g,
		(_, alt, src) => `<img src="${esc(link(src, 'img'))}" alt="${alt}" loading="lazy">`
	);
	s = s.replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, (_, text, href) => {
		const to = link(href.replace(/&amp;/g, '&'), 'a');
		const out = /^https?:/.test(to) ? ' rel="noopener"' : '';
		return `<a href="${esc(to)}"${out}>${text}</a>`;
	});
	s = s.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
	s = s.replace(/(^|[\s(])\*([^*\s][^*]*)\*/g, '$1<em>$2</em>');
	s = s.replace(/(^|[\s(])_([^_\s][^_]*)_(?=[\s).,;:]|$)/g, '$1<em>$2</em>');
	s = s.replace(/\uE001(\d+)\uE001/g, (_, i) => fixHtml(keep[i], link));
	return s.replace(/\uE000(\d+)\uE000/g, (_, i) => `<code>${esc(codes[i])}</code>`);
}

// Pictures in the docs' own HTML point at media/…; send them through link().
const fixHtml = (t, link) =>
	t
		.replace(
			/\b(src|href)="([^"]+)"/g,
			(_, k, v) => `${k}="${esc(link(v, k === 'src' ? 'img' : 'a'))}"`
		)
		.replace(/\swidth="\d+"/, '');

const cells = (row) =>
	row
		.trim()
		.replace(/^\||\|$/g, '')
		.split(/(?<!\\)\|/)
		.map((c) => c.trim());

/**
 * link(href, kind) rewrites a link or picture address for the site.
 * @param {string} src
 * @param {(href: string, kind: string) => string} [link]
 * @returns {{ html: string, toc: { id: string, text: string }[] }}
 */
export function render(src, link = (h) => h) {
	const lines = src.replace(/\r/g, '').split('\n');
	const out = [];
	const toc = [];
	let i = 0;
	const para = [];
	const flush = () => {
		if (para.length) out.push(`<p>${inline(para.join(' '), link)}</p>`);
		para.length = 0;
	};
	while (i < lines.length) {
		const line = lines[i];
		const fence = line.match(/^(`{3,}|~{3,})\s*([\w-]*)/);
		if (fence) {
			flush();
			const close = new RegExp(`^${fence[1][0]}{${fence[1].length},}\\s*$`);
			const body = [];
			i++;
			while (i < lines.length && !close.test(lines[i])) body.push(lines[i++]);
			i++;
			const lang = fence[2];
			out.push(
				`<pre tabindex="0"${lang ? ` data-lang="${esc(lang)}"` : ''}><code>${highlight(body.join('\n'), lang)}</code></pre>`
			);
			continue;
		}
		const h = line.match(/^(#{1,6})\s+(.*)$/);
		if (h) {
			flush();
			const n = h[1].length;
			const id = slug(h[2].replace(/`/g, ''));
			if (n === 2) toc.push({ id, text: h[2].replace(/`/g, '') });
			out.push(
				`<h${n} id="${id}">${inline(h[2], link)}${n > 1 ? ` <a class="anchor" href="#${id}" aria-label="Link to this section">#</a>` : ''}</h${n}>`
			);
			i++;
			continue;
		}
		if (/^\s*$/.test(line)) {
			flush();
			i++;
			continue;
		}
		if (/^<\/?(p|div|details|summary|picture|video)\b/.test(line.trim())) {
			flush();
			const block = [];
			while (i < lines.length && !/^\s*$/.test(lines[i])) block.push(lines[i++]);
			out.push(
				fixHtml(block.join('\n'), link)
					.replace(/\salign="[^"]*"/g, ' class="center"')
					.replace(/<img\b(?![^>]*loading)/g, '<img loading="lazy"')
			);
			continue;
		}
		if (/^---+\s*$/.test(line)) {
			flush();
			out.push('<hr>');
			i++;
			continue;
		}
		if (/^>\s?/.test(line)) {
			flush();
			const q = [];
			while (i < lines.length && /^>\s?/.test(lines[i])) q.push(lines[i++].replace(/^>\s?/, ''));
			out.push(`<blockquote>${render(q.join('\n'), link).html}</blockquote>`);
			continue;
		}
		if (/^\|.*\|\s*$/.test(line) && /^\|?\s*:?-{3,}/.test(lines[i + 1] || '')) {
			flush();
			const head = cells(line);
			i += 2;
			const rows = [];
			while (i < lines.length && /^\|.*\|\s*$/.test(lines[i])) rows.push(cells(lines[i++]));
			out.push(
				`<div class="doc-table" tabindex="0" role="region" aria-label="Table"><table><thead><tr>${head.map((c) => `<th>${inline(c, link)}</th>`).join('')}</tr></thead><tbody>${rows
					.map((r) => `<tr>${r.map((c) => `<td>${inline(c, link)}</td>`).join('')}</tr>`)
					.join('')}</tbody></table></div>`
			);
			continue;
		}
		const li = line.match(/^(\s*)([-*]|\d+\.)\s+(.*)$/);
		if (li) {
			flush();
			const ordered = /\d/.test(li[2]);
			const items = [];
			let pad = /^\s{1,4}/;
			while (i < lines.length) {
				const m = lines[i].match(/^(\s*)([-*]|\d+\.)\s+(.*)$/);
				if (m && m[1].length === li[1].length) {
					items.push([m[3]]);
					// More of the item is indented to where its text starts.
					pad = new RegExp(`^\\s{1,${m[1].length + m[2].length + 1}}`);
					i++;
				} else if (items.length && lines[i].trim() && /^\s+/.test(lines[i])) {
					items[items.length - 1].push(lines[i++].replace(pad, ''));
				} else if (items.length && !lines[i].trim()) {
					// A blank line inside the list: it goes on if the next line is indented (more of the
					// item, such as a code block) or is the next item.
					let j = i;
					while (j < lines.length && !lines[j].trim()) j++;
					const next = lines[j] || '';
					const more = next.match(/^(\s*)([-*]|\d+\.)\s/);
					if (more && more[1].length === li[1].length) i = j;
					else if (/^\s+\S/.test(next) && !more) {
						items[items.length - 1].push('');
						i = j;
					} else break;
				} else break;
			}
			const body = items.map((it) => {
				const [first, ...rest] = it;
				const blocks =
					rest.some((l) => l === '' || /^(`{3,}|~{3,})/.test(l)) ||
					/^\s*([-*]|\d+\.)\s/.test(rest[0] || '');
				const sub = !rest.length
					? ''
					: blocks
						? render(rest.join('\n'), link).html
						: ' ' + inline(rest.join(' '), link);
				return `<li>${inline(first, link)}${sub}</li>`;
			});
			out.push(`<${ordered ? 'ol' : 'ul'}>${body.join('')}</${ordered ? 'ol' : 'ul'}>`);
			continue;
		}
		para.push(line.trim());
		i++;
	}
	flush();
	return { html: out.join('\n'), toc };
}
