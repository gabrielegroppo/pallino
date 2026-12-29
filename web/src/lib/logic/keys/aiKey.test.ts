import { describe, expect, it } from 'vitest';
import type { CloudError } from '$lib/data/account/CloudAccount';
import { aiKeyLine, aiKeyProblem } from './aiKey';

describe('the AI key of the account', () => {
	const rejected = (status: number, code: string): CloudError => ({ kind: 'rejected', status, code, message: '' });

	it('is told by its service and its end', () => {
		expect(aiKeyLine({ service: 'mistral', ending: 'a1b2', updatedAt: '2026-12-29T12:00:00Z' })).toBe('Mistral, key ending in a1b2, saved on 29 Dec 2026');
	});

	it('says why it was not saved', () => {
		expect(aiKeyProblem({ kind: 'wrongCredentials' }, 'google')).toBe('Wrong password');
		expect(aiKeyProblem(rejected(409, 'ai_key_rejected'), 'google')).toContain('Google refuses this key');
		expect(aiKeyProblem(rejected(409, 'ai_no_credit'), 'mistral')).toBe('The Mistral account of this key has no credit');
		expect(aiKeyProblem(rejected(502, 'ai_failed'), 'mistral')).toContain('Mistral couldn’t check the key');
		expect(aiKeyProblem(rejected(400, 'invalid_input'), 'google')).toBe('This doesn’t look like a key');
		expect(aiKeyProblem(rejected(500, 'internal'), 'google')).toBe('The server answered 500.');
		expect(aiKeyProblem({ kind: 'tooManyAttempts' }, 'google')).toContain('wait a minute');
	});
});
