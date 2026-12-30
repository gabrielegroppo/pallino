import { loadMergeCore } from '$lib/logic/core/mergeCore';
import { loadTaskCore } from '$lib/logic/core/sharedCore';

// the app waits for the shared task core with its data (ShellViewModel), and the sync for its own rules: the tests do too
await loadTaskCore();
await loadMergeCore();
