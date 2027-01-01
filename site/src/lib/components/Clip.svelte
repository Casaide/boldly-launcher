<!--
	A recording or picture of the phone, at the phone's shape. A video plays muted and looping while
	it's on screen, and stays on its poster when the device asks for less motion.
-->
<script lang="ts">
	let { src, alt, video, poster }: { src: string; alt: string; video?: string; poster?: string } =
		$props();

	let el: HTMLVideoElement | undefined = $state();

	$effect(() => {
		if (!el) return;
		const v = el;
		const still = matchMedia('(prefers-reduced-motion: reduce)');
		const io = new IntersectionObserver(([e]) => {
			if (e.isIntersecting && !still.matches) v.play().catch(() => {});
			else v.pause();
		});
		io.observe(v);
		return () => io.disconnect();
	});
</script>

<figure class="clip">
	{#if video}
		<video
			bind:this={el}
			src={video}
			{poster}
			aria-label={alt}
			muted
			loop
			playsinline
			preload="none"
			width="360"
			height="800"
		></video>
	{:else}
		<img {src} {alt} loading="lazy" width="360" height="800" />
	{/if}
</figure>
