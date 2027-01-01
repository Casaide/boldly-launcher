import { error } from '@sveltejs/kit';
import { DOC_ORDER, docPage } from '#lib/server/docs.ts';

type Name = (typeof DOC_ORDER)[number];
const isDoc = (s: string): s is Name => (DOC_ORDER as readonly string[]).includes(s);

export const entries = () => DOC_ORDER.map((slug) => ({ slug }));

export const load = ({ params }) => {
	if (!isDoc(params.slug)) error(404, 'No such doc');
	return { doc: docPage(params.slug) };
};
