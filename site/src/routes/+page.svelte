<script lang="ts">
	import { resolve } from '$app/paths';
	import ClaudeScreen from '#lib/components/ClaudeScreen.svelte';
	import Hero from '#lib/components/Hero.svelte';
	import Row from '#lib/components/Row.svelte';
	import Seo from '#lib/components/Seo.svelte';
	import VimScreen from '#lib/components/VimScreen.svelte';
	import { clip, media } from '#lib/media.ts';
	import { DESCRIPTION, PLAY, RELEASES, SHARE, TAGLINE } from '#lib/site.ts';

	let { data } = $props();

	const looks = [
		['strands-flight-light', 'Strands', 'light'],
		['lines-horizon-sea-dark', 'Sea horizon', 'dark'],
		['lines-wave-dusk-light', 'Dusk wave', 'light'],
		['lines-rise-ember-dark', 'Ember rise', 'dark'],
		['lines-fan-sky-light', 'Sky fan', 'light'],
		['lines-horizon-ink-dark', 'Ink horizon', 'dark']
	];
</script>

<Seo path="/" title="Boldly: {TAGLINE}" description={DESCRIPTION} />

<main id="main" class="wide">
	<Hero>
		<h1>{TAGLINE}</h1>
		<p class="lede">
			<strong>A desktop made for your phone.</strong> Ask your agent for a widget, a new look, a routine
			or a whole app, and it’s on your home screen in seconds.
		</p>
		<p class="actions">
			<a class="button main" href="#get-it">Get it</a><a class="button" href={resolve('/gallery')}
				>Things to try</a
			>
		</p>
		<p class="small">
			Free and open source. Works with Claude, ChatGPT and QVAC. No account, no Google services
			needed.
		</p>
	</Hero>

	<Row
		media={clip('agent')}
		alt="A recording: one answer from an agent sets up a dark work home with a row of apps and a Focus routine, shown first as a picture of what would change"
		title="Ask for anything"
	>
		<p class="ask">
			“Set me up for work: dark, focused, my work apps together and a Focus button.”
		</p>
		<p>One answer, and your whole home changes. You see it before it happens.</p>
	</Row>

	<section class="row flip">
		<ClaudeScreen />
		<div class="say">
			<h2>Claude Code, changing your phone</h2>
			<p>
				Open Claude Code on your computer right from Boldly Terminal. Ask it for a widget, an app or
				a whole new home, and it lands on your phone seconds later.
			</p>
			<p>
				Link the computer once and it sends changes straight to your home screen, end-to-end
				encrypted, with no server of ours in between. You see each one first, tap <strong
					>Try it</strong
				>, and Undo puts it back. It runs in tmux, so a lost signal or a locked phone doesn’t end
				the session.
			</p>
			<p class="small">
				Works the same with any agent on your computer, or on a machine in the cloud. <a
					href="{resolve('/docs/[slug]', { slug: 'changes' })}#from-a-computer">How linking works</a
				>
			</p>
		</div>
	</section>

	<section class="row">
		<VimScreen />
		<div class="say">
			<h2>A real terminal in your pocket</h2>
			<p>
				Boldly Terminal is a proper shell made for a phone screen, with git and vim built in. And
				the whole phone answers to it.
			</p>
			<p>
				Write a plugin in vim, turn it on, and it works in routines, widgets and apps like the
				phone’s own.
			</p>
		</div>
	</section>
	<section class="moves">
		<h3>Power moves</h3>
		<ul>
			<li>
				<code>boldly</code><span
					>Everything the phone can do, from Wi-Fi and Bluetooth scans to NFC tags, satellites and
					the torch. One command each.</span
				>
			</li>
			<li>
				<code>boldly watch sensors</code><span
					>Live readings from every sensor, right in the shell.</span
				>
			</li>
			<li>
				<code>boldly plugin new</code><span
					>A small working plugin to start from. <code>edit</code> opens it in vim, <code>on</code> hands
					it to Boldly.</span
				>
			</li>
			<li>
				<code>pkg install python</code><span
					>Python, jq and ripgrep so far. Each package is checked against a pinned hash and lists
					what it may touch.</span
				>
			</li>
			<li>
				<code>boldly edit menu</code><span
					>Change your home from the shell. Boldly checks it and asks first, and <code
						>boldly undo</code
					> puts it back.</span
				>
			</li>
			<li>
				<code>mac claude</code><span
					>Add your computers over Tailscale and each is one word away: a shell, one command, or
					Claude Code.</span
				>
			</li>
		</ul>
		<p><a href={resolve('/docs/[slug]', { slug: 'terminal' })}>All of Boldly Terminal</a></p>
	</section>

	<Row
		media={clip('plugin')}
		alt="A recording: Boldly offers a new Space pictures plugin in a Try this card, you turn it on, and it shows up in What Boldly can do"
		title="Any website, part of your phone"
		flip
	>
		<p>
			Ask your agent to turn a site into a plugin and its news, pictures or timetables live on your
			home screen, in widgets, routines and apps. It reads only the site you named.
		</p>
	</Row>

	<Row
		media={clip('playground')}
		alt="A recording: Playground shows a battery automation as live blocks, tries it, then keeps it"
		title="Your phone, automated"
	>
		<p>
			Build automations from live blocks in Playground: every 30 minutes, if the battery is under
			20%, tell me. Or have routines start by themselves when you get home, plug in or the car comes
			in range.
		</p>
	</Row>

	<Row
		media={clip('page')}
		alt="A recording: swiping right from home opens a page with live trains, the calendar and web search"
		title="A desktop beside your home screen"
		flip
	>
		<p>
			Swipe right for a page of live widgets: your trains, your day, the web. As many pages as you
			like, each one yours to arrange.
		</p>
	</Row>

	<Row
		media={clip('videos')}
		alt="A recording: the Videos app with shelves of film posters from a Jellyfin server"
		title="Real apps, built in minutes"
	>
		<p>
			A films app for your Jellyfin server. A wallet for your loyalty cards. A torch that turns on
			in the dark. Each one is a few files your agent can rewrite.
		</p>
	</Row>

	<Row
		media={clip('files')}
		alt="A recording: one file is saved and home gains a card, a widget and a routine; another is saved and home turns dark"
		title="Power you can see"
		flip
	>
		<p>
			Your whole home is plain text in one folder. Edit it on the phone, from your laptop or from
			Boldly Terminal, and home updates in a second.
		</p>
	</Row>

	<Row
		media={clip('wake')}
		alt="A recording: the phone unlocks with a burst of coloured lines that settle into Boldly’s home"
		title="Feels like home on day one"
	>
		<p>
			Your wallpaper, your apps and your dock, as they were. The power is there when you want it.
		</p>
	</Row>

	<section class="looks">
		<h2>Light, dark, or whatever you ask for</h2>
		<p>
			A few of the looks Boldly comes with, in light and dark. Ask your agent for your own colours
			and lines and they’re on your phone in seconds.
		</p>
		<!-- The strip scrolls sideways, so keys must reach it. -->
		<!-- svelte-ignore a11y_no_noninteractive_tabindex -->
		<div class="strip" tabindex="0" role="region" aria-label="Looks">
			{#each looks as [file, name, mode] (file)}
				<figure>
					<img
						src={media(`looks/${file}.webp`)}
						alt="Boldly’s home in the {name} look, {mode}"
						loading="lazy"
						width="540"
						height="1200"
					/>
					<figcaption>{name}, {mode}</figcaption>
				</figure>
			{/each}
		</div>
	</section>

	<section class="band">
		<h2>Share your setup</h2>
		<p>Your whole home is one file. Send it to a friend, post it, or start from someone else’s.</p>
		<p class="actions">
			<a class="button main" href={resolve('/gallery')}>Things to try</a><a
				class="button"
				href={SHARE}
				rel="noopener">Share yours</a
			>
		</p>
	</section>

	<section class="get" id="get-it">
		<h2>Get it</h2>
		<p class="actions">
			<a class="button main" href={PLAY} rel="noopener">Get it on Google Play</a>
		</p>
		<p>
			New versions come out on GitHub first and reach Play a little later. To get them the day
			they’re out, use <a href="https://github.com/ImranR98/Obtainium" rel="noopener">Obtainium</a>.
			Boldly Terminal is only on GitHub, so Obtainium is the way to get it.
		</p>
		<p class="actions">
			<a class="button" href={data.getBoldly} rel="noopener">Add Boldly to Obtainium</a><a
				class="button"
				href={data.getTerminal}
				rel="noopener">Add Boldly Terminal</a
			>
		</p>
		<p>
			Or download the APK from <a href={RELEASES} rel="noopener">GitHub</a>. Then
			<a href={resolve('/docs/[slug]', { slug: 'start-here' })}>start here</a>.
		</p>
	</section>

	<section class="row os-teaser">
		<div class="say">
			<p class="soon">Coming soon</p>
			<h2>BoldlyOS: Boldly for the whole phone</h2>
			<p>
				Boldly changes your home screen. BoldlyOS goes further: your agent runs on the phone itself,
				with no computer to link, and the lock screen, notifications and settings change by asking
				too. <a href={resolve('/os')}>Why a whole OS</a>
			</p>
		</div>
	</section>
</main>
