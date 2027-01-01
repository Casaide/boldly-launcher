import { DOC_BLURBS, DOC_TITLES, MENU, searchIndex } from '#lib/server/docs.ts';

export const load = () => ({
	groups: MENU.map((g) => ({
		title: g.title,
		docs: g.docs.map((d) => ({ ...d, blurb: DOC_BLURBS[d.name] }))
	})),
	start: DOC_TITLES['start-here'],
	index: searchIndex()
});
