import { ORIGIN } from '#lib/site.ts';

export const prerender = true;

export const GET = () =>
	new Response(`User-agent: *\nAllow: /\n\nSitemap: ${new URL('/sitemap.xml', ORIGIN).href}\n`, {
		headers: { 'content-type': 'text/plain' }
	});
