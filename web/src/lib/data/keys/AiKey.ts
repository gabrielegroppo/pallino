/*
 * The account's key of an AI service on Pallino Cloud (cloud/docs/API.md, «La chiave AI»): one for each account, with
 * which the server reads the texts that programs send to Rambler. The keys of the AI in the Android app are others, and
 * stay on the phone. Here the key only passes by, on its way to the server: it is never kept in this browser.
 */

export type AiService = 'google' | 'mistral';

/** The key as the server tells of it: never the key, only its last four letters. */
export interface AiKey {
	service: AiService;
	ending: string;
	updatedAt: string;
}
