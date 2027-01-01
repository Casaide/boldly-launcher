<!-- One per page (from Casaide/web-playbook templates/Seo.svelte). `path` is the page's path. -->
<script lang="ts">
	import { ORIGIN, SITE_NAME } from '#lib/site.ts';

	let {
		path,
		title,
		description,
		noindex = false
	}: { path: string; title: string; description: string; noindex?: boolean } = $props();

	let canonical = $derived(new URL(path, ORIGIN).href);
	let image = $derived(new URL(`/og/card.jpg?v=${__OG_VERSION__}`, ORIGIN).href);
</script>

<svelte:head>
	<title>{title}</title>
	<meta name="description" content={description} />
	{#if noindex}
		<meta name="robots" content="noindex, nofollow" />
	{:else}
		<link rel="canonical" href={canonical} />
	{/if}
	<meta property="og:site_name" content={SITE_NAME} />
	<meta property="og:title" content={title} />
	<meta property="og:description" content={description} />
	<meta property="og:type" content="website" />
	<meta property="og:url" content={canonical} />
	<meta property="og:image" content={image} />
	<meta property="og:image:width" content="1200" />
	<meta property="og:image:height" content="630" />
	<meta property="og:image:type" content="image/jpeg" />
	<meta
		property="og:image:alt"
		content="The last home screen you’ll install. A desktop made for your phone."
	/>
	<meta property="og:locale" content="en_GB" />
	<meta name="twitter:card" content="summary_large_image" />
</svelte:head>
