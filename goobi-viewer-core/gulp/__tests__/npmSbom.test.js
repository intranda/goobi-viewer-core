/**
 * Tests for the npm SBOM generator (gulp/sbom/npmSbom.js) against a small
 * fixture lockfile and Voyager manifest under fixtures/sbom/.
 */
const path = require('path');
const { Spec, Validation } = require('@cyclonedx/cyclonedx-library');
const {
    packageNameFromPath,
    lockPathFromPath,
    collectCopiedPackages,
    collectBundledPackages,
    resolveClosure,
    buildNpmBom,
    PEER_EXCLUSIONS,
    DEPENDENCY_EXCLUSIONS,
} = require('../sbom/npmSbom');

const fixtures = path.join(__dirname, 'fixtures', 'sbom');
const lock = require(path.join(fixtures, 'package-lock.json'));
const voyagerManifest = require(path.join(fixtures, 'voyager-release.json'));

const input = { lock, rootNames: ['mirador', 'uuid'], voyagerManifest, peerExclusions: [] };

describe('packageNameFromPath', () => {
    test('handles scopes, deep cwd and double slashes', () => {
        expect(packageNameFromPath('node_modules/@podlove/web-player/dist/x.js')).toBe('@podlove/web-player');
        expect(packageNameFromPath('node_modules//leaflet/dist/leaflet.css')).toBe('leaflet');
        expect(packageNameFromPath('node_modules/a/node_modules/b/index.js')).toBe('b');
        expect(packageNameFromPath('/abs/path/node_modules/verovio/dist/v.mjs')).toBe('verovio');
        expect(packageNameFromPath('src/main/x.js')).toBeNull();
    });
});

describe('lockPathFromPath', () => {
    test('returns the lockfile key of the package, keeping nested node_modules', () => {
        expect(lockPathFromPath('node_modules/a/node_modules/b/index.js')).toBe('node_modules/a/node_modules/b');
        expect(lockPathFromPath('/abs/x/node_modules/tone/node_modules/tslib/tslib.es6.mjs')).toBe('node_modules/tone/node_modules/tslib');
        expect(lockPathFromPath('node_modules/@podlove/web-player/dist/x.js')).toBe('node_modules/@podlove/web-player');
        expect(lockPathFromPath('node_modules//leaflet/dist/leaflet.css')).toBe('node_modules/leaflet');
        expect(lockPathFromPath('node_modules/x/node_modules/@s/p/node_modules/q/i.js')).toBe('node_modules/x/node_modules/@s/p/node_modules/q');
        expect(lockPathFromPath('src/main/x.js')).toBeNull();
    });
});

describe('collectCopiedPackages', () => {
    test('reads cwd+src and tabler sources', () => {
        const js = [
            { cwd: 'node_modules/', src: ['bootstrap/dist/js/bootstrap.bundle.min.js*', 'bootstrap/LICENSE'] },
            { cwd: 'node_modules/@podlove/web-player/', src: ['embed.js*', '!*/player/**/*.map'] },
        ];
        const css = [
            { cwd: 'node_modules//leaflet/dist/', src: ['leaflet.css', 'images/*'] },
            { cwd: 'node_modules/', src: 'swiper/swiper-bundle.min.css' },
        ];
        const tabler = [{ variant: 'outline', src: 'node_modules/@tabler/icons/icons/outline/**/*.svg' }];
        expect([...collectCopiedPackages(js, css, tabler)].sort())
            .toEqual(['node_modules/@podlove/web-player', 'node_modules/@tabler/icons', 'node_modules/bootstrap', 'node_modules/leaflet', 'node_modules/swiper']);
    });
});

describe('collectBundledPackages', () => {
    test('ignores own modules and rollup prefixes', () => {
        const ids = ['/x/node_modules/verovio/dist/v.mjs', '\0commonjsHelpers.js', '/x/dev/modules/verovio/toolbar.js',
            '\0/x/node_modules/verovio/dist/v.mjs?commonjs-proxy', '/x/node_modules/tone/node_modules/tslib/tslib.es6.mjs'];
        expect([...collectBundledPackages(ids)]).toEqual(['node_modules/verovio', 'node_modules/tone/node_modules/tslib']);
    });
});

describe('resolveClosure', () => {
    test('follows dependencies and non-optional peers, picks nested versions', () => {
        expect([...resolveClosure(lock, ['mirador']).keys()].sort()).toEqual([
            'node_modules/lodash', 'node_modules/mirador', 'node_modules/mirador/node_modules/uuid', 'node_modules/react',
        ]);
    });

    test('respects peerExclusions', () => {
        expect([...resolveClosure(lock, ['mirador'], { peerExclusions: ['react'] }).keys()])
            .not.toContain('node_modules/react');
    });

    test('fails loudly for a package missing from the lockfile', () => {
        expect(() => resolveClosure(lock, ['does-not-exist'])).toThrow(/does-not-exist/);
    });

    test('fails when a shipped package depends on a dev-only package', () => {
        expect(() => resolveClosure(lock, ['@scope/pkg'])).toThrow(/devonly/);
    });
});

describe('buildNpmBom', () => {
    test('is deterministic and contains voyager', () => {
        const a = JSON.stringify(buildNpmBom(input));
        expect(a).toBe(JSON.stringify(buildNpmBom(input)));
        const bom = JSON.parse(a);
        expect(bom.specVersion).toBe('1.6');
        expect(bom.serialNumber).toBeUndefined();
        expect(bom.metadata.timestamp).toBeUndefined();
        const voyager = bom.components.find((c) => c.purl === 'pkg:github/Smithsonian/dpo-voyager@0.57.1');
        expect(voyager.hashes[0]).toEqual({
            alg: 'SHA-256', content: 'b61fa095c0b62e45ecbd23b2d6bb3ad49bc5df66a7d7149b5582902b8409ad45',
        });
        const refs = bom.components.map((c) => c['bom-ref']);
        expect(refs).toEqual([...refs].sort());
    });

    test('carries purl, version, license, hash and dependency edges from the lockfile', () => {
        const bom = buildNpmBom(input);
        const mirador = bom.components.find((c) => c.name === 'mirador');
        expect(mirador).toMatchObject({ 'bom-ref': 'pkg:npm/mirador@3.0.0', purl: 'pkg:npm/mirador@3.0.0', version: '3.0.0' });
        expect(mirador.hashes[0].alg).toBe('SHA-512');
        expect(mirador.licenses).toEqual([{ license: { id: 'Apache-2.0' } }]);
        expect(bom.components.filter((c) => c.name === 'uuid').map((c) => c.version).sort()).toEqual(['11.0.0', '8.3.2']);
        const edges = bom.dependencies.find((d) => d.ref === 'pkg:npm/mirador@3.0.0');
        expect(edges.dependsOn.sort()).toEqual(['pkg:npm/lodash@4.17.21', 'pkg:npm/react@18.2.0', 'pkg:npm/uuid@8.3.2']);
    });

    test('writes scoped names and license expressions correctly', () => {
        const scopedLock = { packages: { ...lock.packages, 'node_modules/@scope/pkg': { version: '2.0.0', license: '(MIT OR Apache-2.0)' } } };
        const bom = buildNpmBom({ ...input, lock: scopedLock, rootNames: ['@scope/pkg'] });
        const pkg = bom.components.find((c) => c.name === 'pkg');
        expect(pkg).toMatchObject({ group: '@scope', purl: 'pkg:npm/%40scope/pkg@2.0.0' });
        expect(pkg.licenses).toEqual([{ expression: '(MIT OR Apache-2.0)' }]);
    });

    test('keeps one component with the purl as bom-ref when a version sits at several lockfile paths', () => {
        const dupLock = {
            packages: {
                '': {},
                'node_modules/a': { version: '1.0.0', dependencies: { c: '^1' } },
                'node_modules/b': { version: '1.0.0', dependencies: { c: '^1' } },
                'node_modules/a/node_modules/c': { version: '1.0.0' },
                'node_modules/b/node_modules/c': { version: '1.0.0' },
            },
        };
        const bom = buildNpmBom({ lock: dupLock, rootNames: ['a', 'b'] });
        expect(bom.components.map((c) => c['bom-ref'])).toEqual(['pkg:npm/a@1.0.0', 'pkg:npm/b@1.0.0', 'pkg:npm/c@1.0.0']);
        expect(bom.dependencies.find((d) => d.ref === 'pkg:npm/b@1.0.0').dependsOn).toEqual(['pkg:npm/c@1.0.0']);
    });

    test('leaves out dependencies listed in dependencyExclusions', () => {
        const exLock = {
            packages: {
                '': {},
                'node_modules/riot': { version: '3.12.0', dependencies: { 'riot-cli': '^4', 'riot-tmpl': '^3' } },
                'node_modules/riot-cli': { version: '4.1.2', dependencies: { rollup: '^0.57' } },
                'node_modules/riot-tmpl': { version: '3.0.8' },
            },
        };
        const bom = buildNpmBom({ lock: exLock, rootNames: ['riot'], dependencyExclusions: { riot: ['riot-cli'] } });
        expect(bom.components.map((c) => c.name).sort()).toEqual(['riot', 'riot-tmpl']);
    });

    test('takes a nested package from its own lockfile path, not from the top level', () => {
        const nestedLock = {
            packages: {
                '': {},
                'node_modules/c': { version: '1.0.0', dev: true },
                'node_modules/a': { version: '1.0.0' },
                'node_modules/a/node_modules/c': { version: '2.0.0' },
            },
        };
        const bom = buildNpmBom({ lock: nestedLock, rootNames: ['node_modules/a/node_modules/c'] });
        expect(bom.components.map((c) => c['bom-ref'])).toEqual(['pkg:npm/c@2.0.0']);
        expect(bom.dependencies.find((d) => d.ref === 'viewer-core-npm').dependsOn).toEqual(['pkg:npm/c@2.0.0']);
    });

    test('output is valid CycloneDX 1.6', async () => {
        const validator = new Validation.JsonStrictValidator(Spec.Version.v1dot6);
        expect(await validator.validate(JSON.stringify(buildNpmBom(input)))).toBeNull();
    });
});

test('DEPENDENCY_EXCLUSIONS names only riot-cli for riot', () => {
    expect(DEPENDENCY_EXCLUSIONS).toEqual({ riot: ['riot-cli'] });
});

test('PEER_EXCLUSIONS starts empty', () => {
    expect(PEER_EXCLUSIONS).toEqual([]);
});
