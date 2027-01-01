import { DOC_ORDER } from '#lib/server/docs.ts';
import { ORIGIN } from '#lib/site.ts';

const PATHS = ['/', '/gallery', '/docs', ...DOC_ORDER.map((d) => `/docs/${d}`), '/os'];

// Built once with the site, like the pages: a static file on the edge.
export const prerender = true;

export const GET = () => {
	const lastmod = new Date().toISOString().slice(0, 10);
	return new Response(
		`<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${PATHS.map(
			(path) => `\t<url><loc>${new URL(path, ORIGIN).href}</loc><lastmod>${lastmod}</lastmod></url>`
		).join('\n')}\n</urlset>\n`,
		{ headers: { 'content-type': 'application/xml' } }
	);
};
