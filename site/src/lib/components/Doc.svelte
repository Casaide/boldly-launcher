<!-- A docs page: the docs menu beside it (a drop-down on phones), the page rendered from ../docs,
     and the pages before and after it. -->
<script lang="ts">
	import { resolve } from '$app/paths';
	import Seo from './Seo.svelte';
	import DocMenu from './DocMenu.svelte';
	import type { DocPage } from '#lib/server/docs.ts';
	import { REPO } from '#lib/site.ts';

	let { doc }: { doc: DocPage } = $props();
	const href = (name: string) => resolve('/docs/[slug]', { slug: name });
</script>

<Seo path="/docs/{doc.name}" title="{doc.title} · Boldly" description={doc.description} />

<main id="main">
	<div class="docs">
		<nav class="docnav side" aria-label="Docs">
			<DocMenu menu={doc.menu} current={doc.name} toc={doc.toc} />
		</nav>
		<div class="doc-phone">
			<details class="docmenu">
				<summary>Docs <span>· {doc.title}</span></summary>
				<nav class="docnav" aria-label="Docs menu">
					<DocMenu menu={doc.menu} current={doc.name} />
				</nav>
			</details>
			{#if doc.toc.length > 1}
				<details class="docmenu">
					<summary>On this page</summary>
					<ul class="menu-toc">
						{#each doc.toc as t (t.id)}
							<li><a href="#{t.id}">{t.text}</a></li>
						{/each}
					</ul>
				</details>
			{/if}
		</div>
		<article class="doc" class:cookbook={doc.name === 'cookbook'}>
			<!-- eslint-disable-next-line svelte/no-at-html-tags -- our own docs, rendered by md.js -->
			{@html doc.html}
			<nav class="pager" aria-label="Previous and next">
				{#if doc.prev}
					<a class="prev" href={href(doc.prev.name)}><span>Previous</span>{doc.prev.title}</a>
				{/if}
				{#if doc.next}
					<a class="next" href={href(doc.next.name)}><span>Next</span>{doc.next.title}</a>
				{/if}
			</nav>
			<p class="edit">
				<a href="{REPO}/blob/main/docs/{doc.file}" rel="noopener">Change this page on GitHub</a>
			</p>
		</article>
	</div>
</main>
