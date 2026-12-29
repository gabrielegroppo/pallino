/*
 * The account's connection to GitHub (the app's data/github/GitHubConnection.kt; cloud/docs/API.md, «Issue di GitHub»):
 * Pallino Cloud makes a task of each open issue assigned to its user, and the sync brings it as any other. Spaces and
 * projects are named here by their ids in this browser; the account's stay in the data layer.
 */

/** What is typed on GitHub to connect: [text], on the page at [url], until [expiresAt]. */
export interface GitHubCode {
	text: string;
	url: string;
	expiresAt: string;
}

/** Why a connection ended, or, on an active one, why the last round didn't work. */
export type GitHubProblem = 'code_expired' | 'denied' | 'signed_out' | 'unreachable';

/** Where new issues go: a space the user is alone in, and maybe a project of it. */
export interface GitHubPlace {
	space: string;
	project: string | null;
}

export interface GitHubConnection {
	/** Waiting for the code to be typed; connected; no longer, and [problem] says why. */
	state: 'pending' | 'active' | 'ended';
	problem: GitHubProblem | null;
	/** Only while pending. */
	code: GitHubCode | null;
	/** The GitHub username; null until GitHub has said it. */
	login: string | null;
	/** Null when new issues have nowhere to go: the space is gone, or no longer the user's alone. */
	place: GitHubPlace | null;
	/** They go to a space that isn't in this browser (yet). */
	elsewhere: boolean;
	/** The GitHub App is installed somewhere: until then no repository's issues can come. */
	installed: boolean;
	/** Where on GitHub the user chooses the repositories. */
	installUrl: string;
	/** How many tasks to do follow an issue. */
	issues: number;
	/** The last round that worked. */
	syncedAt: string | null;
}
