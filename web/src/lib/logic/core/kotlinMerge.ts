import { changedSince, mergeNote, mergeNoteWords, mergeTask } from '$core/dist/add.mjs';
import type { MergeCore } from './TaskCore';

/** The shared core's rules that join two changes of a record, apart from [kotlinCore]: the page never loads them. */
export const kotlinMerge: MergeCore = { words: mergeNoteWords, task: mergeTask, changedSince, note: mergeNote };
