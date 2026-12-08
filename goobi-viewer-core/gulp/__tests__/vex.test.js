/**
 * Tests for the VEX document derived from dependency-suppression.xml and the
 * release SBOM (gulp/sbom/vex.js).
 */
const fs = require('fs');
const os = require('os');
const path = require('path');
const { spawnSync } = require('child_process');
const { Spec, Validation } = require('@cyclonedx/cyclonedx-library');
const { buildVex, parseSuppressionBlocks } = require('../sbom/vex');
const { checkSuppressions } = require('../dependencySuppressions');

const SERIAL = 'urn:uuid:11111111-2222-4333-8444-555555555555';
const script = path.join(__dirname, '..', 'sbom', 'vex.js');

const releaseBom = {
    bomFormat: 'CycloneDX',
    specVersion: '1.6',
    serialNumber: SERIAL,
    version: 1,
    metadata: {
        component: { type: 'application', group: 'io.goobi.viewer', name: 'viewer-core', version: '26.12', 'bom-ref': 'root-ref' },
    },
    components: [
        { type: 'library', name: 'asm', version: '9.2', 'bom-ref': 'asm-ref', purl: 'pkg:maven/org.ow2.asm/asm@9.2?type=jar' },
        { type: 'library', name: 'asm-commons', version: '9.2', 'bom-ref': 'asm-commons-ref', purl: 'pkg:maven/org.ow2.asm/asm-commons@9.2?type=jar' },
        { type: 'library', name: 'xercesImpl', version: '2.12.2', 'bom-ref': 'xerces-ref', purl: 'pkg:maven/xerces/xercesImpl@2.12.2?type=jar' },
        { type: 'library', name: 'decode-uri-component', version: '0.2.2', 'bom-ref': 'pkg:npm/decode-uri-component@0.2.2', purl: 'pkg:npm/decode-uri-component@0.2.2' },
        { type: 'library', name: 'no-purl', version: '1', 'bom-ref': 'no-purl-ref' },
    ],
};

const xml = `<?xml version="1.0" encoding="UTF-8"?>
<suppressions xmlns="https://jeremylong.github.io/DependencyCheck/dependency-suppression.1.3.xsd">
    <!-- Header comment, not part of any entry. -->

    <!-- ASM is only used to generate stubs;
         no foreign class files are read. -->
    <suppress>
        <notes><![CDATA[
        analysis: not_affected / code_not_reachable
        file name: asm*-9.2.jar
        ]]></notes>
        <packageUrl regex="true">^pkg:maven/org\\.ow2\\.asm/asm.*@.*$</packageUrl>
        <cve>CVE-2026-110257</cve>
        <vulnerabilityName>GHSA-aaaa-bbbb-cccc</vulnerabilityName>
    </suppress>

    <!-- Wrong product. -->
    <suppress>
        <notes><![CDATA[
        analysis: false_positive
        file name: xercesImpl
        ]]></notes>
        <packageUrl regex="true">^pkg:maven/xerces/XERCESIMPL@2\\.12\\.2$</packageUrl>
        <cve>CVE-2017-7503</cve>
    </suppress>

    <!-- Accepted for now. -->
    <suppress until="2027-01-31Z">
        <notes><![CDATA[
        analysis: exploitable / accepted until 2027-01-31
        ]]></notes>
        <packageUrl>pkg:npm/decode-uri-component@0.2.2</packageUrl>
        <cve>CVE-2026-118664</cve>
    </suppress>

    <!-- Not in the release SBOM. -->
    <suppress>
        <notes><![CDATA[
        analysis: not_affected / code_not_present
        ]]></notes>
        <packageUrl regex="true">^pkg:npm/pdfjs\\-dist@.*$</packageUrl>
        <cve>CVE-2024-4367</cve>
    </suppress>

    <!-- Matched by file path only. -->
    <suppress>
        <notes><![CDATA[
        analysis: not_affected / requires_environment
        ]]></notes>
        <filePath regex="true">.*/libs/voyager/.*$</filePath>
        <cve>CVE-2026-17495</cve>
    </suppress>
</suppressions>
`;

const byId = (bom, id) => bom.vulnerabilities.filter((v) => v.id === id);

test('parses every entry with the comment directly above it', () => {
    const blocks = parseSuppressionBlocks(xml);
    expect(blocks).toHaveLength(5);
    expect(blocks[0].comment).toBe('ASM is only used to generate stubs; no foreign class files are read.');
    expect(blocks[0].ids).toEqual(['CVE-2026-110257', 'GHSA-aaaa-bbbb-cccc']);
    expect(blocks[2].until).toBe('2027-01-31Z');
});

test('not_affected entry links every matching component of the release SBOM', () => {
    const { bom } = buildVex({ suppressionsXml: xml, releaseBom });
    const [vuln] = byId(bom, 'CVE-2026-110257');
    expect(vuln.analysis).toEqual({
        state: 'not_affected',
        justification: 'code_not_reachable',
        detail: 'ASM is only used to generate stubs; no foreign class files are read.',
    });
    expect(vuln.affects.map((a) => a.ref)).toEqual([
        'urn:cdx:11111111-2222-4333-8444-555555555555/1#asm-ref',
        'urn:cdx:11111111-2222-4333-8444-555555555555/1#asm-commons-ref',
    ]);
    expect(vuln.source.name).toBe('NVD');
    expect(byId(bom, 'GHSA-aaaa-bbbb-cccc')[0].source.name).toBe('GitHub');
});

test('matches purls without qualifiers and ignoring case, like dependency-check', () => {
    const { bom } = buildVex({ suppressionsXml: xml, releaseBom });
    const [vuln] = byId(bom, 'CVE-2017-7503');
    expect(vuln.analysis).toEqual({ state: 'false_positive', detail: 'Wrong product.' });
    expect(vuln.affects).toEqual([{ ref: 'urn:cdx:11111111-2222-4333-8444-555555555555/1#xerces-ref' }]);
});

test('an accepted risk is exploitable and names its end date', () => {
    const { bom } = buildVex({ suppressionsXml: xml, releaseBom });
    const [vuln] = byId(bom, 'CVE-2026-118664');
    expect(vuln.analysis.state).toBe('exploitable');
    expect(vuln.analysis.detail).toBe('Accepted until 2027-01-31. Accepted for now.');
});

test('entries without a matching component are left out and reported', () => {
    const { bom, unmatched } = buildVex({ suppressionsXml: xml, releaseBom });
    expect(byId(bom, 'CVE-2024-4367')).toEqual([]);
    expect(byId(bom, 'CVE-2026-17495')).toEqual([]);
    expect(unmatched).toEqual(['^pkg:npm/pdfjs\\-dist@.*$', '.*/libs/voyager/.*$']);
});

test('describes the release it belongs to', () => {
    const { bom } = buildVex({ suppressionsXml: xml, releaseBom });
    expect(bom).toMatchObject({ bomFormat: 'CycloneDX', specVersion: '1.6', version: 1 });
    expect(bom.serialNumber).toMatch(/^urn:uuid:[0-9a-f-]{36}$/);
    expect(bom.serialNumber).not.toBe(SERIAL);
    expect(bom.metadata.component).toEqual(releaseBom.metadata.component);
});

test('fails without a serial number in the release SBOM', () => {
    expect(() => buildVex({ suppressionsXml: xml, releaseBom: { ...releaseBom, serialNumber: undefined } })).toThrow(/serialNumber/);
});

test('output is valid CycloneDX 1.6', async () => {
    const { bom } = buildVex({ suppressionsXml: xml, releaseBom });
    const errors = await new Validation.JsonStrictValidator(Spec.Version.v1dot6).validate(JSON.stringify(bom));
    expect(errors).toBeNull();
});

test('finds every entry of the checked-in suppression file, each with its comment', () => {
    const real = fs.readFileSync(path.join(__dirname, '..', '..', '..', 'dependency-suppression.xml'), 'utf8');
    expect(checkSuppressions(real)).toEqual([]);
    const blocks = parseSuppressionBlocks(real);
    const xmlCount = (real.replace(/<!--[\s\S]*?-->/g, '').match(/<suppress[\s>]/g) || []).length;
    expect(blocks).toHaveLength(xmlCount);
    blocks.forEach((block) => {
        expect(block.comment).toBeTruthy();
        expect(block.analysis).toBeTruthy();
        expect(block.ids.length).toBeGreaterThan(0);
    });
});

test('CLI fails with the missing file name', () => {
    const out = path.join(os.tmpdir(), `vex-test-${process.pid}.json`);
    const result = spawnSync(process.execPath, [script, '--suppressions', '/nope.xml', '--sbom', '/nope.json', '--out', out], { encoding: 'utf8' });
    expect(result.status).toBe(1);
    expect(result.stderr).toContain('/nope.xml');
});
