/** The recordings and pictures in ../docs/media, as built URLs. */
const mediaFiles = import.meta.glob('../../../docs/media/{*,looks/*}.{webp,png,jpg,mp4}', {
	query: '?url',
	import: 'default',
	eager: true
}) as Record<string, string>;

const find = (name: string): string | undefined => mediaFiles[`../../../docs/media/${name}`];

/** The built URL of a recording or picture in docs/media ('agent.webp', 'looks/…'). */
export function media(name: string): string {
	const url = find(name);
	if (!url) throw new Error(`docs/media/${name} is missing`);
	return url;
}

export type ClipSource = { src: string; video?: string; poster?: string };

/**
 * A recording by its base name ('agent'): the MP4 with its poster when docs/media has them, which
 * stay sharp at the phone's full size, else the animated WebP.
 */
export function clip(name: string): ClipSource {
	const src = media(`${name}.webp`);
	const video = find(`${name}.mp4`);
	const poster = find(`${name}.jpg`);
	return video && poster ? { src, video, poster } : { src };
}
