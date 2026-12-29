import type { CloudResult } from '$lib/data/account/CloudAccount';
import { CloudHttp, str } from '$lib/data/account/remote/CloudHttp';
import type { AiKey, AiService } from '../AiKey';
import { passwordRefused } from './ApiKeysApi';

/* The route of the account's AI key (/v1/ai-key, API.md «La chiave AI»). */

function aiKeyOf(o: unknown): AiKey {
	const service = str(o, 'service');
	if (service !== 'google' && service !== 'mistral') throw new Error(`unknown service ${service}`);
	return { service, ending: str(o, 'ending'), updatedAt: str(o, 'updated_at') };
}

/** What the AI service said of the key keeps its code, whatever the status: it isn't the server that is busy or down. */
const refused = (status: number, code: string) =>
	passwordRefused(status, code) ?? (code.startsWith('ai_') ? ({ kind: 'rejected', status, code, message: '' } as const) : null);

export class AiKeyApi {
	constructor(private readonly http = new CloudHttp()) {}

	/** null when the account has none. */
	async get(server: string, token: string): Promise<CloudResult<AiKey | null>> {
		const r = await this.http.call<AiKey | null>(server, 'GET', '/v1/ai-key', { token, read: aiKeyOf });
		return !r.ok && r.error.kind === 'rejected' && r.error.status === 404 ? { ok: true, value: null } : r;
	}

	/** Tried with its service first: one it refuses isn't saved, and leaves the key there was. */
	save(server: string, token: string, body: { service: AiService; key: string; password: string }): Promise<CloudResult<AiKey>> {
		return this.http.call(server, 'PUT', '/v1/ai-key', { token, body, read: aiKeyOf, errorFor: refused });
	}

	remove(server: string, token: string): Promise<CloudResult<void>> {
		return this.http.call(server, 'DELETE', '/v1/ai-key', { token });
	}
}
