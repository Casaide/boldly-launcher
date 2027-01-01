<!-- A docs page: the list of docs beside the page, rendered from ../docs. -->
<script lang="ts">
	import { resolve } from '$app/paths';
	import Seo from './Seo.svelte';
	import type { DocPage } from '#lib/server/docs.ts';
	import { REPO } from '#lib/site.ts';

	let { doc }: { doc: DocPage } = $props();
	const href = (name: string) =>
		name ? resolve('/docs/[slug]', { slug: name }) : resolve('/docs');
</script>

<Seo
	path={doc.name ? `/docs/${doc.name}` : '/docs'}
	title="{doc.title} · Boldly"
	description={doc.description}
/>

<main id="main">
	<div class="docs">
		<nav class="docnav" aria-label="Docs">
			<a href={href('')} aria-current={doc.name === '' ? 'page' : undefined}>All docs</a>
			{#each doc.nav as d (d.name)}
				<a href={href(d.name)} aria-current={doc.name === d.name ? 'page' : undefined}>{d.title}</a>
			{/each}
		</nav>
		<article class="doc">
			<!-- eslint-disable-next-line svelte/no-at-html-tags -- our own docs, rendered by md.js -->
			{@html doc.html}
			{#if doc.next}
				<p class="next"><a href={href(doc.next.name)}>Next: {doc.next.title}</a></p>
			{/if}
			<p class="edit">
				<a href="{REPO}/blob/main/docs/{doc.file}" rel="noopener">Change this page on GitHub</a>
			</p>
		</article>
	</div>
</main>
