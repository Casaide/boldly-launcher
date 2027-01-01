/**
 * What the site takes from the repo around it at build time: the docs (../docs/*.md) and the
 * Obtainium links in the README, so the site changes with them.
 */
import readme from '../../../../README.md?raw';

const docFiles = import.meta.glob('../../../../docs/*.md', {
	query: '?raw',
	import: 'default',
	eager: true
}) as Record<string, string>;

/** A doc's Markdown by name ('README', 'start-here', …). */
export function doc(name: string): string {
	const src = docFiles[`../../../../docs/${name}.md`];
	if (src === undefined) throw new Error(`docs/${name}.md is missing`);
	return src;
}

function obtainium(name: string): string {
	const m = readme.match(
		new RegExp(`\\[(?:\\*\\*)?\\[?Add ${name} to Obtainium\\]\\((https://apps\\.obtainium[^)]+)\\)`)
	);
	if (!m) throw new Error(`README: the "Add ${name} to Obtainium" link is missing`);
	return m[1];
}

export const GET_BOLDLY = obtainium('Boldly');
export const GET_TERMINAL = obtainium('Boldly Terminal');
