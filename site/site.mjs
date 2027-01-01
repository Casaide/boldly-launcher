// Where the site lives and what it links to. Change the address here only.
// The address the site is served at. Set SITE_ORIGIN in the build (Cloudflare: Settings > Build > Variables) while it isn't boldly.casaide.eu.
export const ORIGIN = (process.env.SITE_ORIGIN || 'https://boldly.casaide.eu').replace(/\/$/, '')
export const REPO = 'https://github.com/Casaide/boldly-launcher'
export const RELEASES = `${REPO}/releases`
export const ISSUES = `${REPO}/issues`
export const SHARE = `${REPO}/issues/new?template=share.yml`
export const TITLE = 'Boldly'
export const TAGLINE = 'The last home screen you’ll install.'
export const DESCRIPTION = 'Boldly is a desktop made for your phone. Ask your agent for a widget, a new look, a routine or a whole app, and it’s on your home screen in seconds.'
