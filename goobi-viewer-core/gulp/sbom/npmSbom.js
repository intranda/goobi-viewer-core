/*
SBOM (CycloneDX 1.6) of the JavaScript the Goobi viewer ships.

WHAT IS IN IT
-------------
Four sources, each derived from the build configuration instead of kept by hand:

  1. Copied packages: every npm package that depsPathsJS / depsPathsCSS
     (gulp/depsPaths.js) or the Tabler icon sources copy files from.
  2. Bundled packages: every npm package Rollup puts into dist/verovio.js,
     taken from the module list of the bundle (gulp/verovioBundle.js).
  3. Their dependencies: the runtime dependencies of 1 and 2 from
     package-lock.json, transitively - "dependencies" and non-optional
     "peerDependencies". Prebuilt files such as mirador.min.js embed their
     dependencies, mostly peers (React, MUI), so vulnerabilities in them
     affect us. PEER_EXCLUSIONS lists peers that are proven not to be bundled,
     DEPENDENCY_EXCLUSIONS the same for regular dependencies.
  4. Voyager: one entry from libs/voyager/voyager-release.json, the vendored
     release that does not come from npm.

Versions, licenses and integrity hashes come from package-lock.json (or the
Voyager manifest). The output is deterministic - no serial number, no
timestamp, sorted lists - so a diff shows exactly the changed libraries.

UPDATING
--------
    npm run sbom        rewrites src/main/sbom/bom-npm.cdx.json (also runs at
                        the end of npm run copyDeps)
    npm run sbom:check  fails if the checked-in file is out of date
*/
const fs = require('fs');
const path = require('path');
const { Enums, Models, Serialize, Spec, SPDX } = require('@cyclonedx/cyclonedx-library');
const { LIB_DIR, readManifest, releaseUrl } = require('../voyagerRelease');

const OUTPUT_FILE = 'src/main/sbom/bom-npm.cdx.json';
const OUT_OF_DATE_MESSAGE = 'npm SBOM is out of date – run "npm run sbom" in goobi-viewer-core and commit src/main/sbom/bom-npm.cdx.json';

// Peers that a shipped package declares but does not embed in the files we copy.
// Add a package here only with a comment that names the evidence (e.g. a grep of
// the copied bundle), because a wrong entry hides a shipped library from the SBOM.
const PEER_EXCLUSIONS = [];

// Regular dependencies of a shipped package that the copied files do not contain,
// keyed by the shipped package. Same rule as above: each entry names its evidence.
const DEPENDENCY_EXCLUSIONS = {
    // riot-cli provides the "riot" command line binary (and pulls in rollup);
    // riot.min.js and riot+compiler.min.js contain neither riot-cli nor rollup.
    riot: ['riot-cli'],
};

const NODE_MODULES = 'node_modules/';

/** Returns the npm package name a path below node_modules/ belongs to, or null. */
function packageNameFromPath(p) {
    const normalized = String(p).replace(/\/{2,}/g, '/');
    const index = normalized.lastIndexOf(NODE_MODULES);
    if (index === -1) {
        return null;
    }
    const segments = normalized.slice(index + NODE_MODULES.length).split('/');
    if (segments[0].startsWith('@')) {
        return segments.length > 1 && segments[1] ? `${segments[0]}/${segments[1]}` : null;
    }
    return segments[0] || null;
}

/**
 * Returns the package-lock.json key (node_modules/a/node_modules/b) of the npm
 * package a path belongs to, or null. Nested node_modules are kept, so a nested
 * copy is not mistaken for the top-level one.
 */
function lockPathFromPath(p) {
    const segments = String(p).replace(/\/{2,}/g, '/').split('/');
    const start = segments.indexOf('node_modules');
    if (start === -1) {
        return null;
    }
    const key = [];
    let i = start;
    while (segments[i] === 'node_modules' && segments[i + 1]) {
        const scoped = segments[i + 1].startsWith('@');
        if (scoped && !segments[i + 2]) {
            break;
        }
        key.push(...segments.slice(i, i + (scoped ? 3 : 2)));
        i += scoped ? 3 : 2;
    }
    return key.length > 0 ? key.join('/') : null;
}

/** Returns the lockfile paths of all npm packages the copy configuration takes files from. */
function collectCopiedPackages(depsPathsJS, depsPathsCSS, tablerIconSources) {
    const names = new Set();
    for (const entry of [...depsPathsJS, ...depsPathsCSS]) {
        for (const src of [].concat(entry.src)) {
            if (src.startsWith('!')) {
                continue;
            }
            const name = lockPathFromPath((entry.cwd || '') + src);
            if (name) {
                names.add(name);
            }
        }
    }
    for (const source of tablerIconSources) {
        const name = lockPathFromPath(source.src);
        if (name) {
            names.add(name);
        }
    }
    return names;
}

/** Returns the lockfile paths of all npm packages among the module ids of a Rollup bundle. */
function collectBundledPackages(moduleIds) {
    const names = new Set();
    for (const id of moduleIds) {
        // Rollup marks virtual modules with a leading \0; plugins append ?queries.
        const name = lockPathFromPath(id.replace(/^\0/, '').replace(/\?.*$/, ''));
        if (name) {
            names.add(name);
        }
    }
    return names;
}

function parentDir(lockPath) {
    return lockPath.replace(/\/?node_modules\/(?:@[^/]+\/)?[^/]+$/, '');
}

// A shipped root is either a package name or an exact lockfile path (node_modules/...).
function resolveRoot(packages, root) {
    if (root.startsWith(NODE_MODULES)) {
        return packages[root] ? root : null;
    }
    return resolveFrom(packages, '', root);
}

// Node's lookup: node_modules of the requiring package first, then each ancestor up to the root.
function resolveFrom(packages, fromPath, name) {
    let dir = fromPath;
    for (;;) {
        const candidate = (dir ? dir + '/' : '') + NODE_MODULES + name;
        if (packages[candidate]) {
            return candidate;
        }
        if (!dir) {
            return null;
        }
        dir = parentDir(dir);
    }
}

function requiredNames(entry, name, peerExclusions, dependencyExclusions) {
    const peersMeta = entry.peerDependenciesMeta || {};
    const peers = Object.keys(entry.peerDependencies || {})
        .filter((peer) => !(peersMeta[peer] && peersMeta[peer].optional) && !peerExclusions.includes(peer));
    const excluded = dependencyExclusions[name] || [];
    return [...Object.keys(entry.dependencies || {}).filter((dep) => !excluded.includes(dep)), ...peers];
}

function entryName(lockPath, entry) {
    return entry.name || packageNameFromPath(lockPath);
}

/**
 * Resolves the given shipped packages (names or lockfile paths) and their runtime dependencies in a
 * package-lock.json (v2/v3). Returns a map from lockfile path to lockfile entry.
 * Throws when a package cannot be found or a shipped package needs a dev-only one.
 */
function resolveClosure(lock, rootNames, opts = {}) {
    const packages = lock.packages || {};
    const peerExclusions = opts.peerExclusions || PEER_EXCLUSIONS;
    const dependencyExclusions = opts.dependencyExclusions || DEPENDENCY_EXCLUSIONS;
    const result = new Map();
    const queue = [];
    const enqueue = (found, name, requiredBy) => {
        if (!found) {
            throw new Error(`npm SBOM: package "${name}" (required by ${requiredBy}) is not in package-lock.json`);
        }
        if (packages[found].dev) {
            throw new Error(`npm SBOM: package "${name}" (required by ${requiredBy}) is a dev-only package in package-lock.json`);
        }
        if (!result.has(found)) {
            result.set(found, packages[found]);
            queue.push(found);
        }
    };
    for (const root of rootNames) {
        enqueue(resolveRoot(packages, root), root, 'the shipped files');
    }
    while (queue.length > 0) {
        const current = queue.shift();
        for (const name of requiredNames(packages[current], entryName(current, packages[current]), peerExclusions, dependencyExclusions)) {
            enqueue(resolveFrom(packages, current, name), name, packageNameFromPath(current));
        }
    }
    return result;
}

function npmPurl(name, version) {
    return `pkg:npm/${name.replace(/^@/, '%40')}@${version}`;
}

function addLicense(component, license) {
    if (!license || typeof license !== 'string') {
        return;
    }
    if (SPDX.isSupportedSpdxId(license)) {
        component.licenses.add(new Models.SpdxLicense(license));
    } else if (/\s(OR|AND|WITH)\s/.test(license)) {
        component.licenses.add(new Models.LicenseExpression(license));
    } else {
        component.licenses.add(new Models.NamedLicense(license));
    }
}

const INTEGRITY_ALGORITHMS = { sha512: 'SHA-512', sha384: 'SHA-384', sha256: 'SHA-256', sha1: 'SHA-1' };

function addIntegrity(component, integrity) {
    for (const part of String(integrity || '').split(/\s+/)) {
        const match = /^(sha512|sha384|sha256|sha1)-(.+)$/.exec(part);
        if (match) {
            const alg = Enums.HashAlgorithm[INTEGRITY_ALGORITHMS[match[1]]];
            component.hashes.set(alg, Buffer.from(match[2], 'base64').toString('hex'));
        }
    }
}

/** Returns the SBOM component for the vendored Voyager release. */
function voyagerComponent(manifest) {
    const purl = `pkg:github/${manifest.repository}@${manifest.version}`;
    const component = new Models.Component(Enums.ComponentType.Library, manifest.name, {
        version: manifest.version,
        bomRef: purl,
        purl,
    });
    addLicense(component, manifest.license);
    component.hashes.set(Enums.HashAlgorithm['SHA-256'], manifest.sha256);
    component.externalReferences.add(new Models.ExternalReference(
        releaseUrl(manifest.repository, manifest.version), Enums.ExternalReferenceType.Distribution,
    ));
    return component;
}

function sortedJson(serialized) {
    const bom = JSON.parse(serialized);
    const byRef = (a, b) => (a['bom-ref'] < b['bom-ref'] ? -1 : a['bom-ref'] > b['bom-ref'] ? 1 : 0);
    bom.components = (bom.components || []).sort(byRef);
    bom.dependencies = (bom.dependencies || [])
        .map((d) => (d.dependsOn ? { ...d, dependsOn: [...d.dependsOn].sort() } : d))
        .sort((a, b) => (a.ref < b.ref ? -1 : a.ref > b.ref ? 1 : 0));
    return bom;
}

/**
 * Builds the npm SBOM as a CycloneDX 1.6 JSON object. coreVersion is optional:
 * the checked-in file leaves it out so that it does not change with every
 * version bump; the release SBOM carries the version.
 */
function buildNpmBom({ lock, rootNames, voyagerManifest, coreVersion, peerExclusions, dependencyExclusions }) {
    const closure = resolveClosure(lock, rootNames, { peerExclusions, dependencyExclusions });
    const bom = new Models.Bom();
    bom.metadata.component = new Models.Component(Enums.ComponentType.Application, 'viewer-core-npm', {
        group: 'io.goobi.viewer',
        version: coreVersion,
        bomRef: 'viewer-core-npm',
    });

    // The same name@version can sit at several lockfile paths; it becomes one
    // component, because duplicate bom-refs make the serializer replace them
    // with random ones.
    const byPath = new Map();
    const byPurl = new Map();
    for (const [lockPath, entry] of closure) {
        const name = entryName(lockPath, entry);
        const purl = npmPurl(name, entry.version);
        if (byPurl.has(purl)) {
            byPath.set(lockPath, byPurl.get(purl));
            continue;
        }
        const scoped = name.startsWith('@');
        const component = new Models.Component(Enums.ComponentType.Library, scoped ? name.split('/')[1] : name, {
            group: scoped ? name.split('/')[0] : undefined,
            version: entry.version,
            bomRef: purl,
            purl,
        });
        addLicense(component, entry.license);
        addIntegrity(component, entry.integrity);
        byPath.set(lockPath, component);
        byPurl.set(purl, component);
        bom.components.add(component);
    }
    const peers = peerExclusions || PEER_EXCLUSIONS;
    const excluded = dependencyExclusions || DEPENDENCY_EXCLUSIONS;
    for (const [lockPath, entry] of closure) {
        const component = byPath.get(lockPath);
        for (const name of requiredNames(entry, entryName(lockPath, entry), peers, excluded)) {
            component.dependencies.add(byPath.get(resolveFrom(lock.packages, lockPath, name)).bomRef);
        }
    }
    for (const root of rootNames) {
        bom.metadata.component.dependencies.add(byPath.get(resolveRoot(lock.packages, root)).bomRef);
    }
    if (voyagerManifest) {
        const voyager = voyagerComponent(voyagerManifest);
        bom.components.add(voyager);
        bom.metadata.component.dependencies.add(voyager.bomRef);
    }

    const serializer = new Serialize.JsonSerializer(new Serialize.JSON.Normalize.Factory(Spec.Spec1dot6));
    return sortedJson(serializer.serialize(bom, { sortLists: true }));
}

/** Returns the module ids of the Verovio bundle, built in memory without writing it. */
async function verovioModuleIds(coreDir) {
    const { rollup } = require('rollup');
    const { verovioInputOptions } = require('../verovioBundle');
    const bundle = await rollup({ ...verovioInputOptions(coreDir), onwarn: () => {} });
    try {
        return bundle.getModuleIds ? [...bundle.getModuleIds()] : bundle.watchFiles;
    } finally {
        await bundle.close();
    }
}

/**
 * Builds the npm SBOM of the module in coreDir and writes it to
 * src/main/sbom/bom-npm.cdx.json, or with check: true only compares it.
 * Returns whether the file differs (before writing) and its path.
 */
async function generate({ coreDir, check = false }) {
    const { depsPathsJS, depsPathsCSS, tablerIconSources } = require('../depsPaths');
    const lock = JSON.parse(fs.readFileSync(path.join(coreDir, 'package-lock.json'), 'utf8'));
    const rootNames = new Set([
        ...collectCopiedPackages(depsPathsJS, depsPathsCSS, tablerIconSources),
        ...collectBundledPackages(await verovioModuleIds(coreDir)),
    ]);
    const bom = buildNpmBom({
        lock,
        rootNames: [...rootNames].sort(),
        voyagerManifest: readManifest(path.join(coreDir, LIB_DIR)),
    });
    const text = JSON.stringify(bom, null, 2) + '\n';
    const file = path.join(coreDir, OUTPUT_FILE);
    const current = fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : null;
    const changed = current !== text;
    if (changed && !check) {
        fs.mkdirSync(path.dirname(file), { recursive: true });
        fs.writeFileSync(file, text);
    }
    return { changed, path: file };
}

if (require.main === module) {
    const check = process.argv.includes('--check');
    generate({ coreDir: path.join(__dirname, '..', '..'), check })
        .then(({ changed, path: file }) => {
            if (check && changed) {
                console.error(OUT_OF_DATE_MESSAGE);
                process.exit(1);
            }
            console.log(`${check ? 'npm SBOM is current' : changed ? 'npm SBOM written' : 'npm SBOM unchanged'}: ${file}`);
        })
        .catch((error) => {
            console.error(error.message);
            process.exit(1);
        });
}

module.exports = {
    OUTPUT_FILE,
    OUT_OF_DATE_MESSAGE,
    generate,
    PEER_EXCLUSIONS,
    DEPENDENCY_EXCLUSIONS,
    packageNameFromPath,
    lockPathFromPath,
    collectCopiedPackages,
    collectBundledPackages,
    resolveClosure,
    voyagerComponent,
    buildNpmBom,
};
