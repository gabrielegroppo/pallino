import type { MergeCore } from './TaskCore';

/*
 * The rules that join two changes of a record, for the database's worker: fetched the first time there are two to join
 * (a chunk of the worker's own), then used synchronously.
 */

let loaded: MergeCore | null = null;

/** Fetches the rules once; a failure (offline, before the app was cached) lets a later call try again. */
export async function loadMergeCore(): Promise<void> {
	loaded ??= (await import('./kotlinMerge')).kotlinMerge;
}

/** The rules; null until [loadMergeCore] has fetched them. */
export const mergeCore = (): MergeCore | null => loaded;
