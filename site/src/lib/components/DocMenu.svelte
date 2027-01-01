<!-- The docs, grouped, with the contents of the page you're on under its name. -->
<script lang="ts">
	import { resolve } from '$app/paths';
	import type { Menu } from '#lib/server/docs.ts';

	let {
		menu,
		current = '',
		toc = []
	}: { menu: Menu; current?: string; toc?: { id: string; text: string }[] } = $props();
</script>

<a class="menu-all" href={resolve('/docs')} aria-current={current === '' ? 'page' : undefined}
	>All docs</a
>
{#each menu as g (g.title)}
	<p class="menu-group">{g.title}</p>
	<ul>
		{#each g.docs as d (d.name)}
			<li>
				<a
					href={resolve('/docs/[slug]', { slug: d.name })}
					aria-current={current === d.name ? 'page' : undefined}>{d.title}</a
				>
				{#if current === d.name && toc.length}
					<ul class="menu-toc" aria-label="On this page">
						{#each toc as t (t.id)}
							<li><a href="#{t.id}">{t.text}</a></li>
						{/each}
					</ul>
				{/if}
			</li>
		{/each}
	</ul>
{/each}
