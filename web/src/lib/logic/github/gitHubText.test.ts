import { describe, expect, it } from 'vitest';
import type { GitHubConnection } from '$lib/data/github/GitHubConnection';
import { gitHubProblemText, gitHubSpaces, gitHubStatusText } from './gitHubText';

const NOW = new Date(2026, 11, 29, 15, 30);
const ago = (minutes: number) => new Date(NOW.getTime() - minutes * 60_000).toISOString();
const connection = (more: Partial<GitHubConnection> = {}): GitHubConnection => ({
	state: 'active',
	problem: null,
	code: null,
	login: 'ada',
	place: { space: 's1', project: null },
	elsewhere: false,
	installed: true,
	installUrl: 'https://github.com/apps/pallino/installations/new',
	issues: 0,
	syncedAt: ago(0),
	...more
});

describe('what is said of the connection to GitHub', () => {
	it('the issues to do and when they were looked at', () => {
		expect(gitHubStatusText(connection(), NOW)).toBe('No issues to do · Looked just now');
		expect(gitHubStatusText(connection({ issues: 1, syncedAt: ago(1) }), NOW)).toBe('1 issue to do · Looked 1 minute ago');
		expect(gitHubStatusText(connection({ issues: 12, syncedAt: ago(59) }), NOW)).toBe('12 issues to do · Looked 59 minutes ago');
		expect(gitHubStatusText(connection({ syncedAt: ago(90) }), NOW)).toBe('No issues to do · Looked today at 14:00');
		expect(gitHubStatusText(connection({ syncedAt: ago(24 * 60) }), NOW)).toBe('No issues to do · Looked on 28 Dec at 15:30');
	});

	it('before the first look, and when that did not work', () => {
		expect(gitHubStatusText(connection({ syncedAt: null }), NOW)).toBe('Looking at your issues…');
		expect(gitHubStatusText(connection({ syncedAt: null, problem: 'unreachable' }), NOW)).toBe('No issues yet');
	});

	it('a problem has its words; a code that waits has none', () => {
		expect(gitHubProblemText(connection())).toBeNull();
		expect(gitHubProblemText(connection({ state: 'pending' }))).toBeNull();
		expect(gitHubProblemText(connection({ problem: 'unreachable' }))).toMatch(/tries again by itself/);
		expect(gitHubProblemText(connection({ state: 'ended', problem: 'code_expired' }))).toMatch(/expired/);
		expect(gitHubProblemText(connection({ state: 'ended', problem: 'denied' }))).toMatch(/told not to/);
		expect(gitHubProblemText(connection({ state: 'ended', problem: 'signed_out' }))).toMatch(/connect again/);
		// one this version doesn't know
		expect(gitHubProblemText(connection({ state: 'ended', problem: null }))).toMatch(/connect again/);
	});

	it('issues go only to a space on the account with nobody else in it', () => {
		const spaces = [{ id: 'local' }, { id: 'alone' }, { id: 'shared' }, { id: 'theirs' }, { id: 'new' }];
		const me = { id: 'm1' };
		expect(
			gitHubSpaces(spaces, [
				{ spaceId: 'new', role: 'owner', members: [] },
				{ spaceId: 'alone', role: 'owner', members: [me] },
				{ spaceId: 'shared', role: 'owner', members: [me, { id: 'm2' }] },
				{ spaceId: 'theirs', role: 'member', members: [me] }
			])
		).toEqual([{ id: 'alone' }, { id: 'new' }]);
	});
});
