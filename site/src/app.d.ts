// See https://svelte.dev/docs/kit/types#app.d.ts
declare global {
	/** A hash of static/og/card.jpg, set in vite.config.ts, for the preview image's `?v=`. */
	const __OG_VERSION__: string;
	/** The site's address, from SITE_ORIGIN at build time (vite.config.ts). */
	const __SITE_ORIGIN__: string;

	namespace App {
		// interface Error {}
		// interface Locals {}
		// interface PageData {}
		// interface PageState {}
		// interface Platform {}
	}
}

export {};
