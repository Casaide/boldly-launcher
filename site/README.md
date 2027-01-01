# The Boldly website

Plain HTML, CSS and one small script, built from this repo with Node and no
dependencies. The docs pages come from [`../docs`](../docs) and the Obtainium
links from the [README](../README.md), so the site changes with them.

```sh
node build.mjs            # builds dist/
node check.mjs            # links, anchors, nothing from other sites, no leftover Markdown
python3 -m http.server -d dist 4173
```

- `site.mjs`: the address and the links. The address is only here.
- `gallery.mjs`: Things to try. Each item is what you'd ask your agent and the files it sends; **Try on my phone** shares them to Boldly (Open with Boldly), **Copy** puts them on the clipboard for **Use what you copied**.
- `md.mjs`: the small Markdown renderer for the docs.
- `public/`: style, script, the strands pictures (from `launcher/…/assets/strands`, recompressed), `_headers` (no third-party anything), the social picture (`og/card.html`, rendered with `og/render.cjs`).
- `public/site.js`: the moving lines at the top (the launcher's flow from `Drift.kt`, in WebGL) and the gallery buttons. It does nothing when the device asks for less motion.

No cookies, no analytics, and nothing loads from another site; `check.mjs` fails the build if a page tries.

## On Cloudflare

It's a Worker with static assets only (`wrangler.jsonc`), built by Cloudflare from this repo:

1. Cloudflare dashboard › Workers & Pages › Create › Import a repository › `Casaide/boldly-launcher`.
2. Root directory `site`, build command `node build.mjs`, deploy command `npx wrangler deploy` (the default). Production branch `main`.
3. Build watch paths: `site/*`, `docs/*`, `README.md`, so launcher-only changes don't rebuild it.
4. Until the custom domain is on: Settings › Build › Variables and secrets › add `SITE_ORIGIN` with the Worker's own address (`https://boldly-site.<your-subdomain>.workers.dev`), then retry the build. Links to the site itself (canonical, share card, sitemap) use it.
5. Custom domain: Settings › Domains & Routes › add `boldly.casaide.eu` (the zone must be on the same Cloudflare account), then delete `SITE_ORIGIN` and retry the build.
