// Colours the code in the docs at build time: CUE (and JSON), Subroutine (routines) and shell.
// Each language is a list of [class, pattern]; at each place the first pattern that matches
// wins, and anything else is copied as it is. The classes are styled in layout.css:
// c comment, s string, n number, k keyword, p key, f call (a capability or command), v variable.

import { esc } from './md.js';

const string = /"(?:[^"\\\n]|\\.)*"|'[^'\n]*'/y;
const number = /-?\b\d+(?:\.\d+)?(?:ms|s|m|h|d)?\b/y;

/** @type {Record<string, [string, RegExp][]>} */
const LANGS = {
	cue: [
		['c', /\/\/.*/y],
		['p', /"(?:[^"\\\n]|\\.)*"(?=\??:)/y],
		['s', string],
		['p', /#?[A-Za-z_$][\w$-]*(?=\??:)/y],
		['k', /\b(?:true|false|null|if|for|in|let|import|package|string|int|number|bool)\b/y],
		['n', number],
		['f', /#[A-Za-z_]\w*/y]
	],
	subroutine: [
		['c', /(?:\/\/|#).*/y],
		['s', string],
		['k', /(?<=^\s*)title\b|\b(?:else|once|true|false|null)\b(?!:)/my],
		['v', /\$\{?[\w.]+\}?/y],
		['f', /\b[a-z]\w*(?:\.[a-z]\w*)+\b/y],
		['p', /\b[a-z]\w*(?=:)/y],
		['n', number]
	],
	sh: [
		['c', /(?:^|(?<=\s))#.*/y],
		['s', string],
		['v', /\$\{?\w+\}?/y],
		['k', /(?:^|(?<=\s))--?[\w-]+/y],
		['f', /(?:^|(?<=[|;&]\s*)|(?<=^\s+))[\w.-]+/my]
	]
};
LANGS.json = LANGS.cue;
LANGS.shell = LANGS.sh;

/**
 * The code as HTML, coloured if its language is one we know.
 * @param {string} code
 * @param {string} lang
 */
export function highlight(code, lang) {
	const rules = LANGS[lang];
	if (!rules) return esc(code);
	let out = '';
	let plain = '';
	let i = 0;
	while (i < code.length) {
		let hit = null;
		for (const [cls, re] of rules) {
			re.lastIndex = i;
			const m = re.exec(code);
			if (m && m[0]) {
				hit = [cls, m[0]];
				break;
			}
		}
		if (hit) {
			out += esc(plain) + `<span class="${hit[0]}">${esc(hit[1])}</span>`;
			plain = '';
			i += hit[1].length;
		} else {
			// Copy a whole word at once, so no pattern starts in the middle of one.
			const w = /[A-Za-z_]\w*|[^]/y;
			w.lastIndex = i;
			const m = /** @type {RegExpExecArray} */ (w.exec(code));
			plain += m[0];
			i += m[0].length;
		}
	}
	return out + esc(plain);
}
