/**
 * Tests for merging the Maven and npm SBOMs into the release SBOM
 * (gulp/sbom/releaseSbom.js), against mini SBOMs under fixtures/sbom/.
 */
const path = require('path');
const { spawnSync } = require('child_process');
const { mergeReleaseSbom } = require('../sbom/releaseSbom');

const fixtures = path.join(__dirname, 'fixtures', 'sbom');
const mavenBom = require(path.join(fixtures, 'maven-bom.json'));
const npmBom = require(path.join(fixtures, 'npm-bom.json'));
const MAVEN_ROOT = 'pkg:maven/io.goobi.viewer/viewer-core@26.12.0-SNAPSHOT?type=jar';
const RELEASE_ROOT = 'pkg:maven/io.goobi.viewer/viewer-core@26.12?type=jar';
const script = path.join(__dirname, '..', 'sbom', 'releaseSbom.js');

test('root component carries coordinates, bom-ref and manufacturer', () => {
    expect(mergeReleaseSbom({ mavenBom, npmBom, version: '26.12' }).metadata.component).toMatchObject({
        type: 'application',
        group: 'io.goobi.viewer',
        name: 'viewer-core',
        version: '26.12',
        'bom-ref': RELEASE_ROOT,
        manufacturer: { name: 'intranda GmbH' },
    });
});

test('root depends on both former roots', () => {
    const bom = mergeReleaseSbom({ mavenBom, npmBom, version: '26.12' });
    expect(bom.dependencies.find((d) => d.ref === RELEASE_ROOT).dependsOn.sort()).toEqual([MAVEN_ROOT, 'viewer-core-npm']);
});

test('components are the union without duplicates', () => {
    const bom = mergeReleaseSbom({ mavenBom, npmBom, version: '26.12' });
    const refs = bom.components.map((c) => c['bom-ref']);
    expect(new Set(refs).size).toBe(refs.length);
    expect(refs.length).toBe(mavenBom.components.length + npmBom.components.length - 1 + 2);
    expect(refs).toEqual(expect.arrayContaining([MAVEN_ROOT, 'viewer-core-npm', 'shared-ref']));
});

test('folds the Maven root into the release root when both have the same bom-ref', () => {
    const bom = mergeReleaseSbom({ mavenBom, npmBom, version: '26.12.0-SNAPSHOT' });
    const refs = bom.components.map((c) => c['bom-ref']);
    expect(refs).not.toContain(MAVEN_ROOT);
    expect(bom.dependencies.filter((d) => d.ref === MAVEN_ROOT)).toHaveLength(1);
    expect(bom.dependencies.find((d) => d.ref === MAVEN_ROOT).dependsOn.sort()).toEqual([
        'pkg:maven/org.apache.commons/commons-lang3@3.17.0?type=jar',
        'shared-ref',
        'viewer-core-npm',
    ]);
});

test('every dependency ref points to the root or a component', () => {
    const bom = mergeReleaseSbom({ mavenBom, npmBom, version: '26.12' });
    const known = new Set([bom.metadata.component['bom-ref'], ...bom.components.map((c) => c['bom-ref'])]);
    for (const d of bom.dependencies) {
        expect(known.has(d.ref)).toBe(true);
        (d.dependsOn || []).forEach((r) => expect(known.has(r)).toBe(true));
    }
});

test('carries serial number, timestamp, tools and spec version', () => {
    const bom = mergeReleaseSbom({ mavenBom, npmBom, version: '26.12' });
    expect(bom.specVersion).toBe('1.6');
    expect(bom.serialNumber).toMatch(/^urn:uuid:[0-9a-f-]{36}$/);
    expect(bom.serialNumber).not.toBe(mavenBom.serialNumber);
    expect(Date.parse(bom.metadata.timestamp)).not.toBeNaN();
    expect(bom.metadata.tools.components.map((t) => t.name)).toContain('cyclonedx-maven-plugin');
});

test('fails for an empty input', () => {
    expect(() => mergeReleaseSbom({ mavenBom: { ...mavenBom, components: [] }, npmBom, version: '1' })).toThrow(/maven/i);
    expect(() => mergeReleaseSbom({ mavenBom, npmBom: { ...npmBom, components: [] }, version: '1' })).toThrow(/npm/i);
});

test('fails for another spec version', () => {
    expect(() => mergeReleaseSbom({ mavenBom: { ...mavenBom, specVersion: '1.5' }, npmBom, version: '1' })).toThrow(/1\.6/);
});

test('CLI fails with the missing file name', () => {
    const result = spawnSync(process.execPath, [script, '--maven', '/nope', '--npm', path.join(fixtures, 'npm-bom.json'), '--version', '1', '--out', '/tmp/x.json'], { encoding: 'utf8' });
    expect(result.status).toBe(1);
    expect(result.stderr).toContain('/nope');
});

test('CLI takes the version of the Maven root when --version is empty', () => {
    const out = path.join(require('os').tmpdir(), `release-sbom-test-${process.pid}.json`);
    const result = spawnSync(process.execPath, [script, '--maven', path.join(fixtures, 'maven-bom.json'), '--npm', path.join(fixtures, 'npm-bom.json'), '--version', '', '--out', out], { encoding: 'utf8' });
    expect(result.status).toBe(0);
    expect(JSON.parse(require('fs').readFileSync(out, 'utf8')).metadata.component.version).toBe('26.12.0-SNAPSHOT');
    require('fs').unlinkSync(out);
});
