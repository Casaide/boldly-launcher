<script lang="ts">
	import { resolve } from '$app/paths';
	import { page } from '$app/state';
</script>

<svelte:head>
	<title>Not here · Boldly</title>
	<meta name="robots" content="noindex, nofollow" />
</svelte:head>

<main id="main">
	<section class="prose">
		<h1>{page.status === 404 ? 'Nothing here' : 'Something went wrong'}</h1>
		<p>
			Try <a href={resolve('/')}>the start</a>, <a href={resolve('/gallery')}>things to try</a> or
			<a href={resolve('/docs')}>the docs</a>.
		</p>
	</section>
</main>
