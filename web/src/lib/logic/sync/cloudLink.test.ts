import { describe, expect, it } from 'vitest';
import contract from '$core/contracts/cloud-link.json';
import { kotlinCore } from '$lib/logic/core/kotlinCore';

describe('the ring around the initials (core/contracts/cloud-link.json)', () => {
	it.each(contract.cases)('$name', (c) => {
		expect(kotlinCore.cloudLink(c.signedIn, c.ended, c.network, c.failed)).toBe(c.expected);
	});
});
