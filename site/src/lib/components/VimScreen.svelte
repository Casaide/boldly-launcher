<!-- Boldly Terminal with a plugin open in vim, drawn from the real starter plugin. -->
<script lang="ts">
	const lines: [string, string][] = [
		['c', '#!/system/bin/sh'],
		['c', '# uptime: a Boldly plugin.'],
		['', 'if [ "$1" = manifest ]; then'],
		['', "  cat <<'CUE'"],
		['k', 'name: "uptime", version: "0.1.0"'],
		['k', 'summary: "How long this phone has been on"'],
		['k', 'verbs: {'],
		['k', '  "phone.uptime": {'],
		['k', '    title: "How long it’s been on"'],
		['k', '    tier: "read"'],
		['k', '  }'],
		['k', '}'],
		['', 'CUE'],
		['', '  exit 0'],
		['', 'fi'],
		['', ''],
		['', 'up=$(cut -d. -f1 /proc/uptime)'],
		['', 'echo "{\\"hours\\": $((up / 3600))}"']
	];
	const esc = (t: string) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
	const code =
		lines
			.map(
				([kind, text], i) =>
					`<span class="n">${String(i + 1).padStart(2)}</span> <span class="${kind}">${esc(text)}</span>`
			)
			.join('\n') + '\n<span class="tilde">~</span>\n<span class="tilde">~</span>';
</script>

<figure
	class="clip term"
	role="img"
	aria-label="Boldly Terminal on a phone with a plugin open in vim: a short shell script that tells Boldly how long the phone has been on"
>
	<div class="term-screen" aria-hidden="true">
		<p class="term-head"><span>SHELL</span>This phone</p>
		<!-- eslint-disable-next-line svelte/no-at-html-tags -- built above from our own lines, escaped -->
		<pre class="vim">{@html code}</pre>
		<p class="vim-bar"><span>-- INSERT --</span><span>~/boldly/plugins/uptime</span></p>
		<p class="term-keys">
			<span class="w">Write</span><span>esc</span><span>⌫</span><span>←</span><span>→</span><span
				>⌨</span
			>
		</p>
	</div>
</figure>
