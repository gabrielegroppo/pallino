import { describe, expect, it } from 'vitest';
import type { NoteId, SpaceId } from '$lib/data/ids';
import type { NoteHeader } from '$lib/data/notes/Note';
import { noteCard } from './noteLines';

const note = (preview: string, title = ''): NoteHeader => ({ id: 'n' as NoteId, space: 's' as SpaceId, title, preview, tags: [] }) as unknown as NoteHeader;
const card = (preview: string, title = '') => {
	const { head, blocks } = noteCard(note(preview, title));
	return [head, ...blocks.map((b) => `${b.kind} ${b.segs.map((s) => s.text).join('')}`.trim())];
};

describe('a note on a card', () => {
	it('has its name in bold, and under it all it says', () => {
		expect(card('Milk\n\nBread', 'Groceries')).toEqual(['Groceries', 'Paragraph Milk', 'Paragraph Bread']);
	});

	it('without a name has its first line in its place, once', () => {
		expect(card('# Tiramisù\n\nMascarpone, eggs')).toEqual(['Tiramisù', 'Paragraph Mascarpone, eggs']);
	});

	it('starts with its list when that is what is first in it', () => {
		expect(card('- [ ] Milk\n- [x] Bread')).toEqual(['', 'Todo Milk', 'Todo Bread']);
	});

	it('says so when there is nothing in it', () => {
		expect(card('')).toEqual(['Untitled']);
	});
});
