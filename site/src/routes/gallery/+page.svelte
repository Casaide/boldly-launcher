<script lang="ts">
	import { resolve } from '$app/paths';
	import Clip from '#lib/components/Clip.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import { asAnswer, builtIn, tryThese } from '#lib/gallery.js';
	import { highlight } from '#lib/highlight.js';
	import { clip } from '#lib/media.ts';
	import { SHARE } from '#lib/site.ts';

	type Item = (typeof tryThese)[number];

	let toast = $state('');
	let timer: ReturnType<typeof setTimeout> | undefined;
	function say(text: string) {
		toast = text;
		clearTimeout(timer);
		timer = setTimeout(() => (toast = ''), 4500);
	}

	// Try on my phone: the files go to Boldly through the share sheet (Open with Boldly).
	async function share(it: Item) {
		const text = asAnswer(it);
		try {
			if (navigator.share) {
				try {
					await navigator.share({ title: it.title, text });
				} catch (err) {
					if ((err as Error).name !== 'AbortError') throw err;
				}
			} else {
				await navigator.clipboard.writeText(text);
				say('Copied. On your phone, open Boldly and tap Use what you copied.');
			}
		} catch {
			say('That didn’t work here. Long-press the file above to copy it.');
		}
	}

	async function copy(it: Item) {
		try {
			await navigator.clipboard.writeText(asAnswer(it));
			say('Copied. Open Boldly and tap Use what you copied.');
		} catch {
			say('That didn’t work here. Long-press the file above to copy it.');
		}
	}
</script>

<Seo
	path="/gallery"
	title="Things to try · Boldly"
	description="Routines, widgets and looks to try in Boldly, with the files behind them."
/>

<main id="main">
	<div class="intro">
		<h1>Things to try</h1>
		<p>
			On your phone, tap <strong>Try on my phone</strong> and choose Boldly. Nothing changes until
			you tap <strong>Try it</strong>.
		</p>
		<p class="small">
			Or tap <strong>Copy</strong>, then <strong>Use what you copied</strong> in Boldly.
		</p>
	</div>
	<section class="cards" aria-label="Small things to try">
		{#each tryThese as it (it.id)}
			<article class="card" id={it.id} style:--hue={it.hue}>
				<h3>{it.title}</h3>
				<p class="ask">“{it.ask}”</p>
				{#each Object.entries(it.files) as [path, [lang, text]] (path)}
					<p class="path">{path}</p>
					<!-- eslint-disable-next-line svelte/no-at-html-tags -- highlight() escapes the code -->
					<pre data-lang={lang}><code>{@html highlight(text, lang)}</code></pre>
				{/each}
				<p class="where">{it.where}</p>
				<p class="actions">
					<button class="button main" type="button" onclick={() => share(it)}
						>Try on my phone</button
					><button class="button" type="button" onclick={() => copy(it)}>Copy</button>
				</p>
			</article>
		{/each}
	</section>
	<div class="intro">
		<h2>Already in Boldly</h2>
		<p>You can change any of these by asking.</p>
	</div>
	<section class="built">
		{#each builtIn as it (it.id)}
			<article class="row" id={it.id}>
				<Clip {...clip(it.media.replace('.webp', ''))} alt={it.alt} />
				<div class="say">
					<h3>{it.title}</h3>
					<p class="ask">“{it.ask}”</p>
					<p>{it.text}</p>
					<p><a href="{resolve('/docs/[slug]', { slug: it.doc })}#{it.hash}">The files</a></p>
				</div>
			</article>
		{/each}
	</section>
	<section class="band">
		<h2>Made something?</h2>
		<p class="actions"><a class="button main" href={SHARE} rel="noopener">Share yours</a></p>
	</section>
</main>

<p class="toast" role="status" hidden={!toast}>{toast}</p>
