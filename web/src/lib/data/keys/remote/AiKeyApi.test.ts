import { describe, expect, it } from 'vitest';
import { CloudHttp } from '$lib/data/account/remote/CloudHttp';
import { AiKeyApi } from './AiKeyApi';

const SAVED = { service: 'google', ending: 'a1b2', updated_at: '2026-12-29T12:00:00Z' };

/** A server that answers [status] and [json], and what it was asked. */
function answering(status: number, json: unknown) {
	const asked: { method?: string; url: string; body: unknown }[] = [];
	const api = new AiKeyApi(
		new CloudHttp(async (url, init) => {
			asked.push({ method: init?.method, url: String(url), body: init?.body ? JSON.parse(String(init.body)) : null });
			return new Response(status === 204 ? null : JSON.stringify(json), { status });
		})
	);
	return { api, asked };
}
const refusal = (code: string) => ({ error: { code, message: code } });

describe('the route of the AI key', () => {
	it('reads the key of the account, or that there is none', async () => {
		expect(await answering(200, SAVED).api.get('https://c', 't')).toEqual({ ok: true, value: { service: 'google', ending: 'a1b2', updatedAt: SAVED.updated_at } });
		expect(await answering(404, refusal('not_found')).api.get('https://c', 't')).toEqual({ ok: true, value: null });
		expect((await answering(200, { ...SAVED, service: 'another' }).api.get('https://c', 't')).ok).toBe(false);
	});

	it('saves one with the password, and removes it', async () => {
		const { api, asked } = answering(200, SAVED);
		await api.save('https://c/', 't', { service: 'google', key: 'k', password: 'p' });
		expect(asked).toEqual([{ method: 'PUT', url: 'https://c/v1/ai-key', body: { service: 'google', key: 'k', password: 'p' } }]);
		expect((await answering(204, null).api.remove('https://c', 't')).ok).toBe(true);
	});

	it('tells what the AI service said from what the server says', async () => {
		const save = async (status: number, code: string) => {
			const r = await answering(status, refusal(code)).api.save('https://c', 't', { service: 'google', key: 'k', password: 'p' });
			return r.ok ? null : r.error.kind === 'rejected' ? r.error.code : r.error.kind;
		};
		expect(await save(401, 'invalid_credentials')).toBe('wrongCredentials');
		expect(await save(401, 'unauthorized')).toBe('sessionEnded');
		expect(await save(409, 'ai_key_rejected')).toBe('ai_key_rejected');
		expect(await save(429, 'ai_rate_limited')).toBe('ai_rate_limited');
		expect(await save(429, 'rate_limited')).toBe('tooManyAttempts');
		expect(await save(502, 'ai_failed')).toBe('ai_failed');
	});
});
