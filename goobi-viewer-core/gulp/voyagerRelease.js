/*
Vendored copy of Smithsonian Voyager (3D viewer for glTF/glb objects).

WHY THIS IS NOT AN NPM DEPENDENCY
---------------------------------
Smithsonian does not publish Voyager to npm (the npm name "voyager" belongs to
an unrelated project). The supported distribution is the release zip on GitHub,
voyager-tools-v<version>.zip, whose dist/ folder holds the built bundles.

WHAT THE MANIFEST RECORDS
-------------------------
libs/voyager/voyager-release.json pins the release version, the SHA-256 of its
zip and the subset of dist/ the viewer ships. It is the provenance record for
the vendored files and the source for their SBOM entry. Do not edit the files
in libs/voyager/ by hand: they must stay byte-identical to the release.

UPDATING
--------
    npm run update-voyager                    re-extracts the pinned version and
                                              fails if the zip checksum changed
    npm run update-voyager -- --release=X.Y.Z switches to another release and
                                              records its checksum

Both runs replace the folder contents with exactly the listed files. A file
missing from a new release fails the task; to ship a different subset, edit
"files" in the manifest first. Voyager is pre-release software with breaking
changes between versions, and VoyagerSceneBuilder writes scene files in its
format, so test 3D objects after switching versions.
*/
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const JSZip = require('jszip');

const LIB_DIR = 'src/main/resources/META-INF/resources/resources/javascript/libs/voyager';
const MANIFEST_FILE = 'voyager-release.json';
const ZIP_ROOT = 'dist/';

function releaseUrl(repository, version) {
    return `https://github.com/${repository}/releases/download/v${version}/voyager-tools-v${version}.zip`;
}

function sha256(buffer) {
    return crypto.createHash('sha256').update(buffer).digest('hex');
}

function readManifest(libDir) {
    return JSON.parse(fs.readFileSync(path.join(libDir, MANIFEST_FILE), 'utf8'));
}

async function download(url, fetchImpl) {
    const response = await fetchImpl(url);
    if (!response.ok) {
        throw new Error(`Voyager download failed: ${response.status} ${url}`);
    }
    return Buffer.from(await response.arrayBuffer());
}

/**
 * Extracts the listed files from the dist/ folder of a release zip.
 *
 * @param {Buffer} zipBuffer release zip
 * @param {string[]} files paths relative to dist/
 * @returns {Promise<Map<string, Buffer>>} file contents by path
 */
async function extractFiles(zipBuffer, files) {
    const zip = await JSZip.loadAsync(zipBuffer);
    const missing = files.filter((file) => !zip.file(ZIP_ROOT + file));
    if (missing.length) {
        throw new Error(`Voyager release lacks listed files: ${missing.join(', ')}`);
    }
    const contents = new Map();
    for (const file of files) {
        contents.set(file, await zip.file(ZIP_ROOT + file).async('nodebuffer'));
    }
    return contents;
}

/**
 * Replaces the vendored Voyager files with the listed subset of a release.
 *
 * @param {object} [options]
 * @param {string} [options.release] version to switch to; defaults to the pinned one
 * @param {string} [options.libDir] target folder holding the manifest
 * @param {Function} [options.fetchImpl] fetch implementation
 * @returns {Promise<{version: string, sha256: string, fileCount: number, previousVersion: string}>}
 */
async function update({ release, libDir = LIB_DIR, fetchImpl = fetch } = {}) {
    const manifest = readManifest(libDir);
    const version = release || manifest.version;
    const zipBuffer = await download(releaseUrl(manifest.repository, version), fetchImpl);
    const checksum = sha256(zipBuffer);
    if (version === manifest.version && checksum !== manifest.sha256) {
        throw new Error(`Checksum of Voyager ${version} changed: expected ${manifest.sha256}, got ${checksum}`);
    }
    const contents = await extractFiles(zipBuffer, manifest.files);

    for (const entry of fs.readdirSync(libDir)) {
        if (entry !== MANIFEST_FILE) {
            fs.rmSync(path.join(libDir, entry), { recursive: true, force: true });
        }
    }
    for (const [file, buffer] of contents) {
        const target = path.join(libDir, file);
        fs.mkdirSync(path.dirname(target), { recursive: true });
        fs.writeFileSync(target, buffer);
    }
    const updated = { ...manifest, version, sha256: checksum };
    fs.writeFileSync(path.join(libDir, MANIFEST_FILE), JSON.stringify(updated, null, 4) + '\n');

    return { version, sha256: checksum, fileCount: contents.size, previousVersion: manifest.version };
}

module.exports = { LIB_DIR, MANIFEST_FILE, releaseUrl, sha256, readManifest, extractFiles, update };
