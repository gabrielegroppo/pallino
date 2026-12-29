import { describe, expect, it } from 'vitest';
import { CloudHttp } from '$lib/data/account/remote/CloudHttp';
import { GitHubApi, connectionOf } from './GitHubApi';

/** The answer of API.md, «Issue di GitHub». */
const PENDING = {
	connection: {
		state: 'pending',
		problem: null,
		user_code: 'WDJB-MJHT',
		verification_url: 'https://github.com/login/device',
		code_expires_at: '2026-12-29T10:15:00Z',
		login: null,
		space_id: '5e0c',
		project_id: null,
		installed: false,
		install_url: 'https://github.com/apps/pallino/installations/new',
		issues: 0,
		synced_at: null
	}
};

describe('the GitHub routes', () => {
	it('reads a connection, none, and fields that are not there', () => {
		expect(connectionOf(PENDING)).toEqual(PENDING.connection);
		expect(connectionOf({ connection: null })).toBeNull();
		expect(connectionOf({ connection: { state: 'active', install_url: 'https://x' } })).toMatchObject({ login: null, space_id: null, installed: false, issues: 0 });
		expect(() => connectionOf({ connection: {} })).toThrow();
	});

	it('each call has its method, path and body', async () => {
		const sent: [string, string, string | undefined][] = [];
		const api = new GitHubApi(
			new CloudHttp(async (url, init) => {
				sent.push([init!.method!, String(url), init!.body as string | undefined]);
				return init!.method === 'DELETE' || String(url).endsWith('/sync') ? new Response(null, { status: init!.method === 'DELETE' ? 204 : 202 }) : Response.json(PENDING);
			})
		);
		const place = { space_id: 'a', project_id: null };
		expect(await api.get('http://c', 't')).toEqual({ ok: true, value: PENDING.connection });
		expect((await api.connect('http://c', 't', place)).ok).toBe(true);
		expect((await api.move('http://c', 't', { ...place, project_id: 'p' })).ok).toBe(true);
		expect((await api.syncNow('http://c', 't')).ok).toBe(true);
		expect((await api.disconnect('http://c', 't')).ok).toBe(true);
		expect(sent).toEqual([
			['GET', 'http://c/v1/github', undefined],
			['POST', 'http://c/v1/github', '{"space_id":"a","project_id":null}'],
			['PATCH', 'http://c/v1/github', '{"space_id":"a","project_id":"p"}'],
			['POST', 'http://c/v1/github/sync', undefined],
			['DELETE', 'http://c/v1/github', undefined]
		]);
	});
});
