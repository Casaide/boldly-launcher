import tailwindcss from '@tailwindcss/vite';
import { defineConfig } from 'vitest/config';
import adapter from '@sveltejs/adapter-cloudflare';
import { sveltekit } from '@sveltejs/kit/vite';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';

// Chat apps cache a preview image per URL, often for good. The card's URL carries a hash of the
// file, so a new card gets fetched again (web-playbook link-previews.md).
const ogVersion = createHash('sha256')
	.update(readFileSync('static/og/card.jpg'))
	.digest('hex')
	.slice(0, 10);

// The site's address (the Worker's own until a custom domain is on), used by canonical links, the
// share card and the sitemap. A SITE_ORIGIN build variable overrides it.
const origin = (
	process.env.SITE_ORIGIN || 'https://boldly-launcher.withered-union-27a8.workers.dev'
).replace(/\/$/, '');

export default defineConfig({
	define: { __OG_VERSION__: JSON.stringify(ogVersion), __SITE_ORIGIN__: JSON.stringify(origin) },
	// The docs, README and recordings live in the repo around the site (../docs, ../README.md).
	server: { fs: { allow: ['..'] } },
	plugins: [
		tailwindcss(),
		sveltekit({
			compilerOptions: {
				runes: ({ filename }) =>
					filename.split(/[/\\]/).includes('node_modules') ? undefined : true
			},
			adapter: adapter(),
			// Prerendered pages get the policy as a <meta> tag; the other security headers come from
			// _headers (static files) and src/hooks.server.ts (the 404 page).
			csp: {
				mode: 'auto',
				directives: {
					'default-src': ['self'],
					'script-src': ['self'],
					'style-src': ['self', 'unsafe-inline'],
					'font-src': ['self'],
					'img-src': ['self', 'data:'],
					'connect-src': ['self'],
					'object-src': ['none'],
					'base-uri': ['self'],
					'form-action': ['self']
				}
			}
		})
	],
	test: {
		expect: { requireAssertions: true },
		environment: 'node',
		include: ['src/**/*.{test,spec}.ts']
	}
});
