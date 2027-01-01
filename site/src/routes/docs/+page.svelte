<!-- The docs hub: the docs grouped by what you came to do, and a search over every section. -->
<script lang="ts">
	import { resolve } from '$app/paths';
	import Seo from '#lib/components/Seo.svelte';
	import { REPO } from '#lib/site.ts';

	let { data } = $props();
	let query = $state('');
	const href = (doc: string, id = '') =>
		resolve('/docs/[slug]', { slug: doc }) + (id ? `#${id}` : '');
	const found = $derived.by(() => {
		const words = query.toLowerCase().split(/\s+/).filter(Boolean);
		if (!words.length) return [];
		return data.index
			.filter((e) => words.every((w) => `${e.title} ${e.text}`.toLowerCase().includes(w)))
			.slice(0, 12);
	});
</script>

<Seo
	path="/docs"
	title="Docs · Boldly"
	description="How Boldly works: start here, recipes to copy, the folder, routines, apps made of files, Boldly Terminal and questions."
/>

<main id="main">
	<div class="hub">
		<h1>Boldly docs</h1>
		<p class="lede">
			New here? Begin with <a href={href('start-here')}><strong>{data.start}</strong></a>.
		</p>
		<div class="search" role="search">
			<label for="q">Search the docs</label>
			<input id="q" type="search" bind:value={query} placeholder="torch, routines, share…" />
			{#if query.trim()}
				<ul class="found" aria-live="polite">
					{#each found as e (e.doc + e.id)}
						<li>
							<a href={href(e.doc, e.id)}><strong>{e.title}</strong><span>{e.text}</span></a>
						</li>
					{:else}
						<li class="none">Nothing found. Try another word.</li>
					{/each}
				</ul>
			{/if}
		</div>
		{#each data.groups as g (g.title)}
			<section class="hub-group">
				<h2>{g.title}</h2>
				<div class="hub-cards">
					{#each g.docs as d (d.name)}
						<a class="hub-card" href={href(d.name)}
							><strong>{d.title}</strong><span>{d.blurb}</span></a
						>
					{/each}
				</div>
			</section>
		{/each}
		<p class="small">
			The full reference for every file is
			<a href="{REPO}/blob/main/launcher/app/src/main/assets/boldly/GUIDE.md" rel="noopener"
				><code>GUIDE.md</code></a
			>. It ships inside the Boldly folder on the phone too, so it always matches the version you
			have.
		</p>
	</div>
</main>
