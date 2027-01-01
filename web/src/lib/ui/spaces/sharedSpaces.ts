import type { SharedSpace } from '$lib/data/sync/local/SqliteSyncStore';

/** The names of everyone in [shared] but this account (SpaceSharing.others). */
export const othersIn = (shared: SharedSpace | null | undefined): string[] =>
	shared ? shared.members.filter((m) => m.id !== shared.membershipId).map((m) => m.name) : [];

/** Under the space of a note or a task that somebody else made in a space of somebody else's: it stays there. */
export const CANT_MOVE = 'Only the person who made it, or the owner of the space, can move it to another space.';
