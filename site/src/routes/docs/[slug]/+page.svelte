<script lang="ts">
	import Doc from '#lib/components/Doc.svelte';

	let { data } = $props();
</script>

<Doc doc={data.doc} />
