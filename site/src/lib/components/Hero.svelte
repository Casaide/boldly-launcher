<!-- The top of a page: Boldly's moving lines (strands.js) beside the words. -->
<script lang="ts">
	import type { Snippet } from 'svelte';
	import { asset } from '$app/paths';
	import { strands } from '#lib/strands.js';

	let {
		day = 'flight',
		os = false,
		children
	}: { day?: 'flight' | 'warp'; os?: boolean; children: Snippet } = $props();
	const pictures = {
		flight: asset('strands/flight.jpg'),
		warp: asset('strands/warp.jpg'),
		night: asset('strands/flight-night.jpg')
	};

	let box: HTMLDivElement;
	$effect(() => strands(box));
</script>

<section class="hero" class:os>
	<div class="strands" bind:this={box}>
		<picture>
			<source srcset={pictures.night} media="(prefers-color-scheme: dark)" />
			<img class="picture" src={pictures[day]} alt="" width="1560" height="3376" />
		</picture>
	</div>
	<div class="hero-text">{@render children()}</div>
</section>
