import { describe, expect, it } from 'vitest';
import contract from '$core/contracts/task-link.json';
import { kotlinCore } from '$lib/logic/core/kotlinCore';

describe('the web address in a description (core/contracts/task-link.json)', () => {
	it.each(contract.cases)('$name', (c) => {
		expect(kotlinCore.taskLink(c.description)).toEqual(c.link == null ? null : { url: c.link, shown: c.shown });
	});
});
