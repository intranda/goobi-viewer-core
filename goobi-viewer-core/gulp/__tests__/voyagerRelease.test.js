/**
 * Tests for the vendored Voyager release (gulp/voyagerRelease.js): the update
 * task against an in-memory release zip, and the checked-in manifest against
 * the files actually shipped in libs/voyager.
 */
const fs = require('fs');
const os = require('os');
const path = require('path');
const JSZip = require('jszip');
const voyagerRelease = require('../voyagerRelease');

// __dirname is <module>/gulp/__tests__; the module root is two levels up.
const moduleRoot = path.join(__dirname, '..', '..');

async function releaseZip(entries) {
    const zip = new JSZip();
    for (const [file, content] of Object.entries(entries)) {
        zip.file('dist/' + file, content);
    }
    return zip.generateAsync({ type: 'nodebuffer' });
}

function fetchReturning(buffer) {
    return jest.fn().mockResolvedValue({ ok: true, arrayBuffer: () => Promise.resolve(buffer) });
}

function listFiles(dir, prefix = '') {
    return fs.readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
        const relative = prefix + entry.name;
        return entry.isDirectory() ? listFiles(path.join(dir, entry.name), relative + '/') : [relative];
    });
}

describe('voyagerRelease.update', function () {
    let libDir;

    function writeManifest(manifest) {
        fs.writeFileSync(path.join(libDir, voyagerRelease.MANIFEST_FILE), JSON.stringify(manifest));
    }

    beforeEach(function () {
        libDir = fs.mkdtempSync(path.join(os.tmpdir(), 'voyager-'));
    });

    afterEach(function () {
        fs.rmSync(libDir, { recursive: true, force: true });
    });

    test('should replace the folder with the listed release files and keep the manifest', async function () {
        const zip = await releaseZip({ 'js/viewer.js': 'viewer', 'LICENSE.md': 'license', 'unlisted.js': 'skip' });
        writeManifest({ repository: 'owner/repo', version: '1.0.0', sha256: voyagerRelease.sha256(zip), files: ['LICENSE.md', 'js/viewer.js'] });
        fs.writeFileSync(path.join(libDir, 'stale.js'), 'old');
        const fetchImpl = fetchReturning(zip);

        const result = await voyagerRelease.update({ libDir, fetchImpl });

        expect(fetchImpl).toHaveBeenCalledWith('https://github.com/owner/repo/releases/download/v1.0.0/voyager-tools-v1.0.0.zip');
        expect(listFiles(libDir).sort()).toEqual(['LICENSE.md', 'js/viewer.js', voyagerRelease.MANIFEST_FILE].sort());
        expect(fs.readFileSync(path.join(libDir, 'js/viewer.js'), 'utf8')).toBe('viewer');
        expect(result).toEqual(expect.objectContaining({ version: '1.0.0', fileCount: 2 }));
    });

    test('should record version and checksum when switching to another release', async function () {
        const zip = await releaseZip({ 'LICENSE.md': 'license' });
        writeManifest({ repository: 'owner/repo', version: '1.0.0', sha256: 'old', files: ['LICENSE.md'] });

        await voyagerRelease.update({ release: '2.0.0', libDir, fetchImpl: fetchReturning(zip) });

        const manifest = voyagerRelease.readManifest(libDir);
        expect(manifest.version).toBe('2.0.0');
        expect(manifest.sha256).toBe(voyagerRelease.sha256(zip));
    });

    test('should fail without touching the folder when the pinned release zip has a different checksum', async function () {
        const zip = await releaseZip({ 'LICENSE.md': 'tampered' });
        writeManifest({ repository: 'owner/repo', version: '1.0.0', sha256: 'expected', files: ['LICENSE.md'] });
        fs.writeFileSync(path.join(libDir, 'LICENSE.md'), 'original');

        await expect(voyagerRelease.update({ libDir, fetchImpl: fetchReturning(zip) })).rejects.toThrow('Checksum of Voyager 1.0.0 changed');
        expect(fs.readFileSync(path.join(libDir, 'LICENSE.md'), 'utf8')).toBe('original');
    });

    test('should fail without touching the folder when the release lacks a listed file', async function () {
        const zip = await releaseZip({ 'LICENSE.md': 'license' });
        writeManifest({ repository: 'owner/repo', version: '1.0.0', sha256: 'old', files: ['LICENSE.md', 'js/gone.js'] });
        fs.writeFileSync(path.join(libDir, 'LICENSE.md'), 'original');

        await expect(voyagerRelease.update({ release: '2.0.0', libDir, fetchImpl: fetchReturning(zip) })).rejects.toThrow('js/gone.js');
        expect(fs.readFileSync(path.join(libDir, 'LICENSE.md'), 'utf8')).toBe('original');
    });

    test('should fail when the download is not successful', async function () {
        writeManifest({ repository: 'owner/repo', version: '1.0.0', sha256: 'old', files: [] });
        const fetchImpl = jest.fn().mockResolvedValue({ ok: false, status: 404 });

        await expect(voyagerRelease.update({ libDir, fetchImpl })).rejects.toThrow('Voyager download failed: 404');
    });
});

describe('checked-in Voyager release', function () {
    const libDir = path.join(moduleRoot, voyagerRelease.LIB_DIR);
    const manifest = voyagerRelease.readManifest(libDir);

    test('should ship exactly the files listed in the manifest', function () {
        const shipped = listFiles(libDir).filter((file) => file !== voyagerRelease.MANIFEST_FILE);

        expect(shipped.sort()).toEqual([...manifest.files].sort());
    });

    test('should pin a release version and the SHA-256 of its zip', function () {
        expect(manifest.version).toMatch(/^\d+\.\d+\.\d+$/);
        expect(manifest.sha256).toMatch(/^[0-9a-f]{64}$/);
    });
});
