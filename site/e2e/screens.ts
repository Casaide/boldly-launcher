/** Every screen we test. A new page goes here so the layout and accessibility checks cover it. */
export type Screen = { name: string; path: string };

const DOCS = [
	'start-here',
	'cookbook',
	'folder',
	'changes',
	'capabilities',
	'routines',
	'apps',
	'terminal',
	'agents',
	'faq'
];

export const SCREENS: Screen[] = [
	{ name: 'home', path: '/' },
	{ name: 'things to try', path: '/gallery' },
	{ name: 'docs', path: '/docs' },
	...DOCS.map((d) => ({ name: `docs: ${d}`, path: `/docs/${d}` })),
	{ name: 'BoldlyOS', path: '/os' },
	{ name: 'not found', path: '/no-such-page' }
];

export const WIDTHS = [320, 360, 390, 430, 1280];
