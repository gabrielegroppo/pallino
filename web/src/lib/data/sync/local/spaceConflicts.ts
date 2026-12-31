/** Two spaces with one name, as [SPACE_CONFLICTS] keeps them: their names then, and their ids (none in one kept before 0.31). */
export interface StoredSpaceConflict {
	kept: string;
	renamed: string;
	keptId?: string;
	renamedId?: string;
}

export function readSpaceConflicts(text: string | null | undefined): StoredSpaceConflict[] {
	try {
		const v = JSON.parse(text ?? '[]');
		return Array.isArray(v) ? v.filter((c) => typeof c?.kept === 'string' && typeof c?.renamed === 'string') : [];
	} catch {
		return [];
	}
}
