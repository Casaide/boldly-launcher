<script lang="ts">
	import './layout.css';
	import { asset, resolve } from '$app/paths';
	import { page } from '$app/state';
	import { ISSUES, RELEASES, REPO } from '#lib/site.ts';

	let { children } = $props();
	const here = (p: string) => (page.url.pathname.startsWith(p) ? 'page' : undefined);
</script>

<svelte:head>
	<link rel="icon" href={asset('icon.png')} type="image/png" />
	<link rel="apple-touch-icon" href={asset('icon.png')} />
	<meta name="theme-color" content="#F7F5F0" media="(prefers-color-scheme: light)" />
	<meta name="theme-color" content="#121A33" media="(prefers-color-scheme: dark)" />
</svelte:head>

<a class="skip" href="#main">Skip to the page</a>
<header class="top">
	<a class="brand" href={resolve('/')}
		><img src={asset('icon.png')} alt="" width="32" height="32" /><span>Boldly</span></a
	>
	<nav aria-label="Site">
		<a href={resolve('/gallery')} aria-current={here('/gallery')}>Try</a>
		<a href={resolve('/docs')} aria-current={here('/docs')}>Docs</a>
		<a href={resolve('/os')} aria-current={here('/os')}>BoldlyOS</a>
		<a class="gh" href={REPO} rel="noopener">GitHub</a>
	</nav>
</header>

{@render children()}

<footer class="foot">
	<div>
		<p><strong>Boldly</strong> is free and open source (Apache 2.0). Made by Casaide.</p>
		<p>No cookies, no tracking.</p>
	</div>
	<nav aria-label="More">
		<a href="{resolve('/')}#get-it">Get it</a>
		<a href={resolve('/docs/[slug]', { slug: 'faq' })}>Questions and privacy</a>
		<a href={ISSUES} rel="noopener">Issues</a>
		<a href={RELEASES} rel="noopener">Releases</a>
		<a href={REPO} rel="noopener">Source</a>
	</nav>
</footer>
