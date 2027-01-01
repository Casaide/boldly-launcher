import { error } from '@sveltejs/kit';
import { DOC_ORDER, docPage } from '#lib/server/docs.ts';

export const entries = () => DOC_ORDER.map((slug) => ({ slug }));

export const load = ({ params }) => {
	if (!(DOC_ORDER as readonly string[]).includes(params.slug)) error(404, 'No such doc');
	return { doc: docPage(params.slug) };
};
