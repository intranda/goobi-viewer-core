/**
 * Checks that the checked-in npm SBOM (src/main/sbom/bom-npm.cdx.json) still
 * matches what package-lock.json, gulp/depsPaths.js, the Verovio bundle and the
 * Voyager manifest describe.
 */
const path = require('path');
const { generate, OUT_OF_DATE_MESSAGE } = require('../sbom/npmSbom');

// __dirname is <module>/gulp/__tests__; the module root is two levels up.
const coreDir = path.join(__dirname, '..', '..');

test('the checked-in npm SBOM is current', async () => {
    const { changed } = await generate({ coreDir, check: true });
    if (changed) {
        throw new Error(OUT_OF_DATE_MESSAGE);
    }
    expect(changed).toBe(false);
}, 120000);
