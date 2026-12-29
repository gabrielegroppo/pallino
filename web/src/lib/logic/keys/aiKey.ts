import { errorText, type CloudError } from '$lib/data/account/CloudAccount';
import type { AiKey, AiService } from '$lib/data/keys/AiKey';

/** What to know of an AI service before giving Pallino Cloud a key of it. */
export interface AiServiceInfo {
	id: AiService;
	name: string;
	/** Where its keys are made. */
	keysPage: string;
	/** What its plans mean for who uses Rambler. */
	note: string;
}

export const AI_SERVICES: AiServiceInfo[] = [
	{
		id: 'google',
		name: 'Google',
		keysPage: 'https://aistudio.google.com/apikey',
		note: 'On the free plan it reads 20 texts a day, and Google may use them to improve its products.'
	},
	{
		id: 'mistral',
		name: 'Mistral',
		keysPage: 'https://console.mistral.ai/api-keys',
		note: 'Its free plan doesn’t include the API: the account needs a paid plan or prepaid credit.'
	}
];

export function serviceName(id: AiService): string {
	return AI_SERVICES.find((s) => s.id === id)?.name ?? id;
}

/** The key that is on the account: "Google, key ending in a1b2, saved on 29 Dec 2026". */
export function aiKeyLine(key: AiKey): string {
	const day = new Date(key.updatedAt).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
	return `${serviceName(key.service)}, key ending in ${key.ending}, saved on ${day}`;
}

/** Why the key wasn't saved, for a person. */
export function aiKeyProblem(error: CloudError, service: AiService): string {
	const name = serviceName(service);
	if (error.kind === 'wrongCredentials') return 'Wrong password';
	if (error.kind !== 'rejected') return errorText(error);
	switch (error.code) {
		case 'ai_key_rejected':
			return `${name} refuses this key: check that it is all there`;
		case 'ai_no_credit':
			return `The ${name} account of this key has no credit`;
		case 'ai_rate_limited':
		case 'ai_failed':
			return `${name} couldn’t check the key: try again in a while`;
		case 'invalid_input':
			return 'This doesn’t look like a key';
		default:
			return errorText(error);
	}
}
