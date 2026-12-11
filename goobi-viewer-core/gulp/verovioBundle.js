/*
Rollup input options of the Verovio bundle (dist/verovio.js).

Shared by the gulp task that writes the bundle and by the npm SBOM generator,
which builds the same bundle in memory to learn which npm packages end up in it.
*/
const path = require('path');
const nodeResolve = require('@rollup/plugin-node-resolve');
const commonjs = require('@rollup/plugin-commonjs');
const cleanup = require('rollup-plugin-cleanup');

const MODULES_ROOT = 'src/main/resources/META-INF/resources/resources/javascript/dev/modules/';

/**
 * Returns the Rollup input options for the Verovio bundle. Paths are resolved
 * against coreDir (the goobi-viewer-core directory), so the result does not
 * depend on the working directory.
 */
function verovioInputOptions(coreDir = path.join(__dirname, '..')) {
    return {
        input: path.join(coreDir, MODULES_ROOT, 'verovio/verovio.js'),
        plugins: [
            nodeResolve({
                browser: true,
                preferBuiltins: false,
                exportConditions: ['import', 'module', 'browser', 'default'],
                rootDir: coreDir,
            }),
            commonjs({
                include: [path.join(coreDir, 'node_modules/**')],
                ignoreDynamicRequires: true,
            }),
            cleanup(),
        ],
    };
}

module.exports = { verovioInputOptions };
