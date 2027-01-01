# The Boldly website

SvelteKit, Tailwind and TypeScript, prerendered and served by a Cloudflare Worker, set up as
[Casaide/web-playbook](https://github.com/Casaide/web-playbook) describes and with the same
packages and versions as the Casaide site. The docs pages come from [`../docs`](../docs), the
recordings from [`../docs/media`](../docs/media) and the Obtainium links from the
[README](../README.md), so the site changes with them.

```sh
npm ci
npm run dev                   # local server
npm run check                 # types and a11y warnings (warnings fail)
npm run lint                  # prettier --check and eslint; `npm run format` fixes formatting
npm run test:unit -- --run    # vitest: every doc renders with no Markdown left over
npx playwright test           # WCAG 2.2 AA, "nothing cut off" at 320–1280px, links, no third-party requests
npm run og                    # re-render static/og/card.jpg from scripts/og-card.html
```

Where things are:

- `src/routes/`: the pages (home, Things to try, the docs, BoldlyOS), `layout.css` (Boldly's light and night looks), robots.txt and the sitemap.
- `src/lib/site.ts`: the links and the headline. The address comes from the build (below).
- `src/lib/gallery.js`: Things to try. Each item is what you'd ask your agent and the files it sends; **Try on my phone** shares them to Boldly (Open with Boldly), **Copy** puts them on the clipboard for **Use what you copied**.
- `src/lib/md.js` and `src/lib/server/docs.ts`: the docs, rendered at build time. Links to other docs stay on the site; the rest of the repo goes to GitHub.
- `src/lib/media.ts`: recordings by name. An `.mp4` with a `.jpg` poster in `docs/media` plays as a video; otherwise the `.webp`.
- `src/lib/strands.js`: the moving lines at the top (the launcher's flow from `Drift.kt`, in WebGL). It does nothing when the device asks for less motion. The pictures in `static/strands/` are the launcher's, drawn at twice the size so they stay sharp.
- `_headers` and `csp` in `vite.config.ts`: the security headers. No cookies, no analytics, nothing loaded from another site; `e2e/site.e2e.ts` checks the last one.

## On Cloudflare

A Worker with static assets (`wrangler.jsonc`), built by Cloudflare from this repo:

1. Workers & Pages › Create › Import a repository › `Casaide/boldly-launcher`.
2. Project name `boldly-launcher` (the `name` in `wrangler.jsonc` must match), root directory `site`, build command `npm run build`, deploy command `npx wrangler deploy`, production branch `main`.
3. Build watch paths: `site/*`, `docs/*`, `README.md`, so launcher-only changes don't rebuild it.
4. The address, `boldly.casaide.org`, is a custom domain in `wrangler.jsonc`: the deploy attaches it (casaide.org is a zone on the same Cloudflare account) and Cloudflare makes its DNS record and certificate. It is also the default in `vite.config.ts`, which canonical links, the share card and the sitemap use; a `SITE_ORIGIN` build variable overrides it.
5. The workers.dev address still works, but `_headers` tells search engines not to index it.

Where this differs from the playbook, and why:

- It lives in `site/` inside boldly-launcher, so the docs and recordings it shows are the same files the app's README uses. Hence the root directory and watch paths.
- The words are in the Svelte pages rather than Markdown files, because each home section is tied to its recording. The docs are Markdown, from `../docs`.
- The docs use a small renderer (`md.js`) instead of `marked`, so no new packages were needed.
