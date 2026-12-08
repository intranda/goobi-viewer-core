/*
Release SBOM (CycloneDX 1.6) of the viewer-core artifact: merges the Maven SBOM
(target/bom.json, Java libraries) and the npm SBOM (src/main/sbom/bom-npm.cdx.json,
JavaScript libraries) under one root component for the release.

cyclonedx-cli merge is not used: its root has no bom-ref, no manufacturer and
no dependency edges to the merged parts. The CLI only validates the result.

    node gulp/sbom/releaseSbom.js --maven <file> --npm <file> [--version <v>] --out <file>

Without --version (or with an empty one, as on branch builds) the release SBOM
takes the version of the Maven SBOM's root.
*/
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const SPEC_VERSION = '1.6';
const MANUFACTURER = 'intranda GmbH';

function releaseRef(version) {
    return `pkg:maven/io.goobi.viewer/viewer-core@${version}?type=jar`;
}

function checkInput(bom, label) {
    if (!bom || bom.specVersion !== SPEC_VERSION) {
        throw new Error(`${label} SBOM: specVersion must be ${SPEC_VERSION}, is ${bom && bom.specVersion}`);
    }
    if (!Array.isArray(bom.components) || bom.components.length === 0) {
        throw new Error(`${label} SBOM has no components`);
    }
    if (!bom.metadata || !bom.metadata.component || !bom.metadata.component['bom-ref']) {
        throw new Error(`${label} SBOM has no root component with a bom-ref`);
    }
}

function toolKey(tool) {
    return [tool.group, tool.name, tool.version].join(':');
}

function mergeTools(boms) {
    const components = new Map();
    const services = new Map();
    for (const bom of boms) {
        const tools = bom.metadata.tools;
        if (!tools || Array.isArray(tools)) {
            continue;
        }
        (tools.components || []).forEach((t) => components.has(toolKey(t)) || components.set(toolKey(t), t));
        (tools.services || []).forEach((t) => services.has(toolKey(t)) || services.set(toolKey(t), t));
    }
    const result = {};
    if (components.size > 0) {
        result.components = [...components.values()];
    }
    if (services.size > 0) {
        result.services = [...services.values()];
    }
    return result;
}

/**
 * Merges the Maven and npm SBOMs into the release SBOM. The two former roots
 * become components the new root depends on. When the Maven root already is
 * the release artifact (same bom-ref), it is folded into the new root and
 * keeps its dependency edges there.
 */
function mergeReleaseSbom({ mavenBom, npmBom, version }) {
    checkInput(mavenBom, 'Maven');
    checkInput(npmBom, 'npm');
    if (!version) {
        throw new Error('release SBOM: version is missing');
    }
    const rootRef = releaseRef(version);
    const mavenRoot = mavenBom.metadata.component;
    const npmRoot = npmBom.metadata.component;
    const foldMavenRoot = mavenRoot['bom-ref'] === rootRef;

    const components = new Map();
    const formerRoots = foldMavenRoot ? [npmRoot] : [mavenRoot, npmRoot];
    for (const component of [...mavenBom.components, ...npmBom.components, ...formerRoots]) {
        if (!components.has(component['bom-ref'])) {
            components.set(component['bom-ref'], component);
        }
    }

    const edges = new Map();
    const addEdges = (ref, dependsOn) => {
        if (!edges.has(ref)) {
            edges.set(ref, new Set());
        }
        (dependsOn || []).forEach((d) => edges.get(ref).add(d));
    };
    for (const dependency of [...(mavenBom.dependencies || []), ...(npmBom.dependencies || [])]) {
        addEdges(dependency.ref, dependency.dependsOn);
    }
    addEdges(rootRef, formerRoots.map((c) => c['bom-ref']));

    return {
        bomFormat: 'CycloneDX',
        specVersion: SPEC_VERSION,
        serialNumber: `urn:uuid:${crypto.randomUUID()}`,
        version: 1,
        metadata: {
            timestamp: new Date().toISOString(),
            tools: mergeTools([mavenBom, npmBom]),
            component: {
                type: 'application',
                'bom-ref': rootRef,
                manufacturer: { name: MANUFACTURER },
                group: 'io.goobi.viewer',
                name: 'viewer-core',
                version,
                purl: rootRef,
            },
        },
        components: [...components.values()],
        dependencies: [...edges].map(([ref, dependsOn]) => ({ ref, dependsOn: [...dependsOn].sort() })),
    };
}

function parseArgs(argv) {
    const args = {};
    for (let i = 0; i < argv.length; i += 2) {
        if (!argv[i].startsWith('--') || argv[i + 1] === undefined) {
            throw new Error(`unexpected argument: ${argv[i]}`);
        }
        args[argv[i].slice(2)] = argv[i + 1];
    }
    for (const name of ['maven', 'npm', 'out']) {
        if (!args[name]) {
            throw new Error(`--${name} is missing`);
        }
    }
    return args;
}

function readBom(file) {
    if (!fs.existsSync(file)) {
        throw new Error(`SBOM file not found: ${file}`);
    }
    return JSON.parse(fs.readFileSync(file, 'utf8'));
}

if (require.main === module) {
    try {
        const args = parseArgs(process.argv.slice(2));
        const mavenBom = readBom(args.maven);
        const version = args.version || (mavenBom.metadata && mavenBom.metadata.component && mavenBom.metadata.component.version);
        const bom = mergeReleaseSbom({ mavenBom, npmBom: readBom(args.npm), version });
        fs.mkdirSync(path.dirname(path.resolve(args.out)), { recursive: true });
        fs.writeFileSync(args.out, JSON.stringify(bom, null, 2) + '\n');
        console.log(`release SBOM written: ${args.out} (${bom.components.length} components)`);
    } catch (e) {
        console.error(`release SBOM: ${e.message}`);
        process.exit(1);
    }
}

module.exports = { mergeReleaseSbom, releaseRef };
