import type { Handle } from '@sveltejs/kit/hooks';

/**
 * Security headers for responses the Worker renders (the 404 page). Prerendered pages are static
 * assets that skip this: they get the same headers from `_headers`. The CSP comes from `csp` in
 * vite.config.ts.
 */
export const handle: Handle = async ({ event, resolve }) => {
	const response = await resolve(event);
	response.headers.set('x-content-type-options', 'nosniff');
	response.headers.set('referrer-policy', 'strict-origin-when-cross-origin');
	response.headers.set('permissions-policy', 'camera=(), microphone=(), geolocation=()');
	// A CSP <meta> tag can't carry frame-ancestors, so framing is refused here as in _headers.
	response.headers.set('x-frame-options', 'DENY');
	if (event.url.protocol === 'https:') {
		response.headers.set('strict-transport-security', 'max-age=63072000; includeSubDomains');
	}
	if (response.status >= 400) response.headers.set('x-robots-tag', 'noindex');
	return response;
};
