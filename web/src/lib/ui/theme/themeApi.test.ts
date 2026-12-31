import { fileURLToPath } from 'node:url';
import { expect, it } from 'vitest';
import { PALETTE_NAMES, PALETTES } from './palettes';
import { spaceShape } from './spaceShapes';

/**
 * What the server says of the palettes (GET /v1/theme/spaces) is what the apps draw. After a change to a colour or a
 * shape, `npx vitest run src/lib/ui/theme/themeApi.test.ts -u` writes the server's file again.
 */
it('gives the server the colours and shapes of the spaces', async () => {
	const styles = PALETTES.map((p, i) => ({ name: PALETTE_NAMES[i], color: p.main, path: spaceShape(i).fill }));
	const file = fileURLToPath(new URL('../../../../../cloud/internal/httpapi/theme_spaces.json', import.meta.url));
	await expect(`[\n${styles.map((s) => `  ${JSON.stringify(s)}`).join(',\n')}\n]\n`).toMatchFileSnapshot(file);
});
