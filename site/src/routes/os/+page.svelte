<script lang="ts">
	import { resolve } from '$app/paths';
	import Hero from '#lib/components/Hero.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import { REPO } from '#lib/site.ts';
</script>

<Seo
	path="/os"
	title="BoldlyOS · Boldly"
	description="BoldlyOS: Boldly for the whole phone, with the agent on the phone itself. Coming soon."
/>

<main id="main">
	<Hero day="warp" os>
		<p class="soon">Coming soon</p>
		<h1>BoldlyOS</h1>
		<p class="lede">Boldly for the whole phone.</p>
	</Hero>
	<section class="prose">
		<h2>Why a whole OS?</h2>
		<p>
			An app, even a home screen, only reaches so far. Boldly can change your home screen, but the
			rest of the phone still belongs to Android, and your agent has to work from a computer.
			BoldlyOS removes both limits.
		</p>
		<ul>
			<li>
				<strong>Your agent runs on the phone.</strong> Ask, and it changes the phone in seconds. There’s
				no computer to link.
			</li>
			<li>
				<strong>The whole phone is yours to reshape.</strong> The lock screen, notifications, recents
				and settings change by asking, the same way your home screen does, with Try it and Undo.
			</li>
			<li><strong>No Google.</strong> Built on /e/OS, for the Fairphone 6 first.</li>
			<li><strong>Nothing to redo.</strong> Everything you make in Boldly works there.</li>
		</ul>
		<h2>When?</h2>
		<p>
			It isn’t ready yet. Watch Boldly on GitHub to hear first, and get Boldly today to start
			building your phone.
		</p>
		<p class="actions">
			<a class="button main" href="{resolve('/')}#get-it">Get Boldly</a><a
				class="button"
				href={REPO}
				rel="noopener">Watch on GitHub</a
			>
		</p>
	</section>
</main>
