import type { CloudResult } from '$lib/data/account/CloudAccount';
import { CloudHttp, optStr, str } from '$lib/data/account/remote/CloudHttp';

/*
 * The GitHub routes of Pallino Cloud's API v1 (/v1/github, API.md «Issue di GitHub»; the app's HttpGitHubApi). Spaces and
 * projects are their ids on the account, times ISO-8601 text.
 */

export interface GitHubDto {
	state: string;
	problem: string | null;
	user_code: string | null;
	verification_url: string | null;
	code_expires_at: string | null;
	login: string | null;
	space_id: string | null;
	project_id: string | null;
	installed: boolean;
	install_url: string;
	issues: number;
	synced_at: string | null;
}

/** Where new issues go, as the account names it. */
export interface GitHubPlaceDto {
	space_id: string;
	project_id: string | null;
}

export function connectionOf(o: unknown): GitHubDto | null {
	const c = (o as Record<string, unknown>)?.connection;
	if (c == null) return null;
	const r = c as Record<string, unknown>;
	return {
		state: str(c, 'state'),
		problem: optStr(c, 'problem'),
		user_code: optStr(c, 'user_code'),
		verification_url: optStr(c, 'verification_url'),
		code_expires_at: optStr(c, 'code_expires_at'),
		login: optStr(c, 'login'),
		space_id: optStr(c, 'space_id'),
		project_id: optStr(c, 'project_id'),
		installed: r.installed === true,
		install_url: str(c, 'install_url'),
		issues: typeof r.issues === 'number' ? r.issues : 0,
		synced_at: optStr(c, 'synced_at')
	};
}

export class GitHubApi {
	constructor(private readonly http = new CloudHttp()) {}

	get(server: string, token: string): Promise<CloudResult<GitHubDto | null>> {
		return this.http.call(server, 'GET', '/v1/github', { token, read: connectionOf });
	}

	/** Asks GitHub for a code: the server waits for its answer, a little longer than it does for its own. */
	connect(server: string, token: string, body: GitHubPlaceDto): Promise<CloudResult<GitHubDto | null>> {
		return this.http.call(server, 'POST', '/v1/github', { token, body, read: connectionOf });
	}

	move(server: string, token: string, body: GitHubPlaceDto): Promise<CloudResult<GitHubDto | null>> {
		return this.http.call(server, 'PATCH', '/v1/github', { token, body, read: connectionOf });
	}

	syncNow(server: string, token: string): Promise<CloudResult<void>> {
		return this.http.call(server, 'POST', '/v1/github/sync', { token });
	}

	disconnect(server: string, token: string): Promise<CloudResult<void>> {
		return this.http.call(server, 'DELETE', '/v1/github', { token });
	}
}
