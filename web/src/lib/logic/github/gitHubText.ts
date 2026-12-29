import type { GitHubConnection } from '$lib/data/github/GitHubConnection';

/*
 * What a person reads of their connection to GitHub, and which spaces its issues can go to (the app's
 * ui/github/GitHubText.kt).
 */

/** What happened to the connection, or null when all is well. */
export function gitHubProblemText(c: GitHubConnection): string | null {
	if (c.state === 'pending') return null;
	if (c.state === 'active') return c.problem ? 'GitHub couldn’t be reached last time: Pallino Cloud tries again by itself.' : null;
	switch (c.problem) {
		case 'code_expired':
			return 'The code expired before it was typed on GitHub.';
		case 'denied':
			return 'GitHub was told not to connect.';
		default:
			return 'GitHub has ended the connection. Your tasks are still here: connect again to keep them in step with their issues.';
	}
}

/** "3 issues to do · Looked just now". */
export function gitHubStatusText(c: GitHubConnection, now: Date): string {
	if (c.syncedAt == null) return c.problem ? 'No issues yet' : 'Looking at your issues…';
	const issues = c.issues === 0 ? 'No issues to do' : c.issues === 1 ? '1 issue to do' : `${c.issues} issues to do`;
	return `${issues} · Looked ${lookedText(c.syncedAt, now)}`;
}

function lookedText(iso: string, now: Date): string {
	const at = new Date(iso);
	const minutes = Math.floor((now.getTime() - at.getTime()) / 60_000);
	if (minutes < 1) return 'just now';
	if (minutes < 60) return minutes === 1 ? '1 minute ago' : `${minutes} minutes ago`;
	const time = at.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
	if (at.toDateString() === now.toDateString()) return `today at ${time}`;
	return `on ${at.toLocaleDateString('en-GB', { day: 'numeric', month: 'short' })} at ${time}`;
}

/**
 * The spaces issues can go to, in the order of [spaces]: those on the account with nobody else in them. In a shared one
 * everybody would read the titles of private repositories, and close issues in the user's name.
 */
export function gitHubSpaces<S extends { id: string }>(spaces: S[], shared: { spaceId: string; role: string; members: unknown[] }[]): S[] {
	const alone = new Set(shared.filter((s) => s.role === 'owner' && s.members.length <= 1).map((s) => s.spaceId));
	return spaces.filter((s) => alone.has(s.id));
}
