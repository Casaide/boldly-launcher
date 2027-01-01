<!-- One home-page section: a recording beside its words (the other way round when `flip`). -->
<script lang="ts">
	import type { Snippet } from 'svelte';
	import Clip from './Clip.svelte';

	import type { ClipSource } from '#lib/media.ts';

	let {
		media,
		alt,
		title,
		flip = false,
		children
	}: {
		media: ClipSource;
		alt: string;
		title: string;
		flip?: boolean;
		children: Snippet;
	} = $props();
</script>

<section class="row" class:flip>
	<Clip {...media} {alt} />
	<div class="say">
		<h2>{title}</h2>
		{@render children()}
	</div>
</section>
