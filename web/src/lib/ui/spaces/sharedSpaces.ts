import type { SharedSpace } from '$lib/data/sync/local/SqliteSyncStore';

/** The names of everyone in [shared] but this account (SpaceSharing.others). */
export const othersIn = (shared: SharedSpace | null | undefined): string[] =>
	shared ? shared.members.filter((m) => m.id !== shared.membershipId).map((m) => m.name) : [];
