const gulp = require('gulp');
const path = require('path');
const fs = require('fs');
const os = require('os');
const XML = require('pixl-xml');

const less = require('gulp-less');
const sourcemaps = require('gulp-sourcemaps');
const concat = require('gulp-concat');
const header = require('gulp-header');
const riot = require('gulp-riot');
const rename = require('gulp-rename');
const merge = require('merge-stream');
const through = require('through2');
const svgmin = require('gulp-svgmin');
const cheerio = require('cheerio');
const colors = require('ansi-colors');
const log = require('fancy-log');
const { spawn } = require('child_process');

const { rollup } = require('rollup');
const terser = require('gulp-terser');

const postcss = require('gulp-postcss');
const autoprefixer = require('autoprefixer');
const reporter = require('postcss-reporter');
const { depsPathsJS, depsPathsCSS, tablerIconSources } = require('./gulp/depsPaths');
const replaywebpagePatch = require('./gulp/replaywebpagePatch');
const bootstrapCss = require('./gulp/bootstrapCss');
const voyagerRelease = require('./gulp/voyagerRelease');
const tokenCheck = require('./gulp/tokenCheck');
const tokenReport = require('./gulp/tokenCheck/report');
const themeTokenReport = require('./gulp/tokenCheck/renames');

const isWin = process.platform === 'win32';
const toPosix = (p) => (p ? p.replace(/\\/g, '/') : p);
const joinPosix = (...segs) => toPosix(path.join(...segs));

const cleanup = require('rollup-plugin-cleanup');
const nodeResolve = require('@rollup/plugin-node-resolve');
const commonjs = require('@rollup/plugin-commonjs');

const paths = {
    jsDevRoot: 'src/main/resources/META-INF/resources/resources/javascript/dev/',
    jsModulesRoot: 'src/main/resources/META-INF/resources/resources/javascript/dev/modules/',
    jsDistRoot: 'src/main/resources/META-INF/resources/resources/javascript/dist/',
    cssRoot: 'src/main/resources/META-INF/resources/resources/css/',
    cssDistRoot: 'src/main/resources/META-INF/resources/resources/css/dist/',
    lessRoot: 'src/main/resources/META-INF/resources/resources/css/less/',
    staticRoot: 'src/main/resources/META-INF/resources',
};

const iconOutputRoot = joinPosix(paths.staticRoot, 'resources', 'icons');

const banner = `/*!
 * This file is part of the Goobi viewer - a content presentation and management application for digitized objects.
 * - http://www.intranda.com
 * - http://digiverso.com
 * GPLv2 or later. NO WARRANTY.
 */\n`;

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Feature-Toggles                                                     ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/** Toggle Autoprefixer warnings (set GV_APWARN=0 to hide locally). */
const SHOW_AP_WARNINGS = process.env.GV_APWARN !== '0';

/** Optional: completely disable Autoprefixer (set GV_AUTOPREFIX=0). */
const ENABLE_AUTOPREFIX = process.env.GV_AUTOPREFIX !== '0';

/** Optional: verbose file list for sync-all (set GV_SYNC_VERBOSE=1). */
const VERBOSE_SYNC = process.env.GV_SYNC_VERBOSE === '1';

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Resolve deployment/Core/Theme directories                            ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Computes `DEPLOYMENT_DIR` (running webapp root) and local repo roots.
 * Honors environment overrides and falls back to a standard ~/git layout.
 *
 * Env overrides (all optional):
 *   GV_CORE_DIR   : absolute path to the core repo
 *   GV_THEME_DIR  : absolute path to the theme repo
 *   GV_VIEWER_CFG : absolute path to config_viewer.xml
 *   GV_GULP_CFG   : absolute path to ~/.config/gulp_userconfig.json
 *
 * @returns {{DEPLOYMENT_DIR:string, CORE_DIR:string, THEME_DIR:string}}
 * @throws {Error} If the user config or viewer XML cannot be read/parsed.
 */
function resolveDirs() {
    const home = os.homedir();

    const gulpCfgPath = process.env.GV_GULP_CFG || path.join(home, '.config', 'gulp_userconfig.json');
    const viewerCfgPath =
        process.env.GV_VIEWER_CFG ||
        (isWin ? path.join('C:', 'opt', 'digiverso', 'viewer', 'config', 'config_viewer.xml') : path.join('/', 'opt', 'digiverso', 'viewer', 'config', 'config_viewer.xml'));

    // Read gulp user config (JSON)
    let cfg;
    try {
        cfg = JSON.parse(fs.readFileSync(path.resolve(gulpCfgPath), 'utf-8'));
    } catch (e) {
        throw new Error(`Cannot parse ${gulpCfgPath}: ${e.message}`);
    }

    // Read viewer XML config
    let viewerConfig;
    try {
        viewerConfig = XML.parse(fs.readFileSync(path.resolve(viewerCfgPath), 'utf-8'));
    } catch (e) {
        throw new Error(`Cannot parse ${viewerCfgPath}: ${e.message}`);
    }

    const theme = viewerConfig?.viewer?.theme || {};
    const special = theme.specialName && String(theme.specialName);
    const mainTheme = String(theme.mainTheme || 'reference');

    // Discover the actual theme repo directory name under ~/git/goobi-viewer/,
    // since it may differ from mainTheme (e.g. repo "hub-evifa" vs config "evifa").
    const gitViewerDir = path.join(home, 'git', 'goobi-viewer');
    let themeRepoDir = null;
    try {
        const entries = fs.readdirSync(gitViewerDir);
        themeRepoDir = entries.find((e) => e === `theme-${mainTheme}`) || entries.find((e) => e.startsWith('theme-') && e.includes(mainTheme)) || null;
    } catch {
        // gitViewerDir does not exist or is not readable — fall back to convention
    }

    // Also scan cfg.tomcat_dir for a deployed theme folder whose name may differ
    // from mainTheme (e.g. "goobi-viewer-theme-hub-evifa" instead of "goobi-viewer-theme-evifa").
    // Also handles multi-module builds where the webapp is deployed as "theme-<name>" (no "goobi-viewer-" prefix).
    let tomcatThemeDir = null;
    try {
        const entries = fs.readdirSync(cfg.tomcat_dir);
        tomcatThemeDir =
            entries.find((e) => e === `goobi-viewer-theme-${mainTheme}`) ||
            entries.find((e) => e === `theme-${mainTheme}`) ||
            entries.find((e) => e.startsWith('goobi-viewer-theme-') && e.includes(mainTheme)) ||
            entries.find((e) => e.startsWith('theme-') && e.includes(mainTheme)) ||
            null;
    } catch {
        // tomcat_dir does not exist or is not readable
    }

    // Deployment target
    let deployDir;

    if (special && special.length) {
        deployDir =
            [path.join(cfg.tomcat_dir, `goobi-viewer-theme-${special}`), path.join(cfg.tomcat_dir, `theme-${special}`)].find((c) => fs.existsSync(c)) ||
            path.join(cfg.tomcat_dir, `goobi-viewer-theme-${special}`);
    } else {
        const candidates = [
            // tomcat webapps: exact config name (legacy prefix)
            path.join(cfg.tomcat_dir, `goobi-viewer-theme-${mainTheme}`),
            // tomcat webapps: short prefix used in multi-module builds
            path.join(cfg.tomcat_dir, `theme-${mainTheme}`),
            // tomcat webapps: discovered folder name (handles repo name ≠ config name)
            ...(tomcatThemeDir ? [path.join(cfg.tomcat_dir, tomcatThemeDir)] : []),
            // tomcat webapps: git repo dir name
            ...(themeRepoDir ? [path.join(cfg.tomcat_dir, themeRepoDir)] : []),
            // dev target: conventional name
            path.join(home, 'git', 'goobi-viewer', `goobi-viewer-theme-${mainTheme}`, `goobi-viewer-theme-${mainTheme}`, 'target', 'viewer'),
            // dev target: actual repo dir name
            ...(themeRepoDir ? [path.join(gitViewerDir, themeRepoDir, themeRepoDir, 'target', 'viewer')] : []),
        ];

        deployDir = candidates.find((c) => fs.existsSync(c)) || candidates[0];
    }

    // Repo roots
    const coreDir = process.env.GV_CORE_DIR || __dirname;

    let themeDir = process.env.GV_THEME_DIR || null;
    if (!themeDir) {
        if (themeRepoDir) {
            const innerDir = path.join(gitViewerDir, themeRepoDir, themeRepoDir);
            themeDir = fs.existsSync(innerDir) ? innerDir : path.join(gitViewerDir, themeRepoDir);
        } else {
            themeDir = path.join(home, 'git', 'goobi-viewer', `goobi-viewer-theme-${mainTheme}`, `goobi-viewer-theme-${mainTheme}`);
        }
    }

    return { DEPLOYMENT_DIR: deployDir, CORE_DIR: coreDir, THEME_DIR: themeDir };
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Helpers: Gulp-related helpers                                        ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Validates that a directory exists and is a directory.
 *
 * @param {string} label Short name used in error messages.
 * @param {string} dir Absolute path to check.
 * @throws {Error} If the path does not exist or is not a directory.
 */
function assertDirExists(label, dir) {
    if (!dir) throw new Error(`${label} not resolved`);
    try {
        const st = fs.statSync(dir);
        if (!st.isDirectory()) throw new Error(`${label} is not a directory: ${dir}`);
    } catch {
        throw new Error(`${label} does not exist: ${dir}`);
    }
}

/* Resolve once on load, assert lazily for tasks that require deployment */
const { DEPLOYMENT_DIR, CORE_DIR, THEME_DIR } = (() => {
    const dirs = resolveDirs();
    return dirs;
})();

let deploymentDirChecked = false;
function requireDeploymentDir() {
    if (!deploymentDirChecked) {
        assertDirExists('DEPLOYMENT_DIR', DEPLOYMENT_DIR);
        deploymentDirChecked = true;
    }
}

const homeDir = os.homedir();
const prettyPath = (p) => (p ? toPosix(String(p).replace(homeDir, '~')) : '');

/**
 * Returns a safe destination stream into a deployment subfolder.
 * If the target subfolder does not exist, emits a warning and returns a no-op
 * passthrough (so nothing is written and the watcher stays alive).
 *
 * @param {string} subPath Subdirectory inside `DEPLOYMENT_DIR`.
 * @returns {NodeJS.ReadWriteStream} A gulp destination or a no-op stream.
 */
function safeDest(subPath) {
    const full = path.join(DEPLOYMENT_DIR, subPath);
    fs.mkdirSync(full, { recursive: true });
    if (!fs.existsSync(full)) {
        log(colors.yellow(`[deploy] target does not exist, skipping: ${prettyPath(full)}`));
        return through.obj((f, _e, cb) => cb(null, f));
    }
    return gulp.dest(full);
}

/**
 * Optional gulp-plumber integration.
 * If installed, prevents pipe breaking on plugin errors and logs them.
 * If not installed, returns a no-op passthrough so pipelines keep working.
 *
 * @returns {NodeJS.ReadWriteStream} A transform stream usable in Gulp pipes.
 */
let plumber = null;
try {
    plumber = require('gulp-plumber');
} catch {}
const noopThrough = () => through.obj((f, _e, cb) => cb(null, f));

function guard() {
    return plumber
        ? plumber({
              errorHandler(err) {
                  log(colors.red(err && err.message ? err.message : String(err)));
                  if (this && typeof this.emit === 'function') this.emit('end');
              },
          })
        : noopThrough();
}

/**
 * Formats a high-resolution timer difference into milliseconds string.
 *
 * @param {bigint} t0 A monotonic timestamp from `process.hrtime.bigint()`.
 * @returns {string} e.g. "123 ms".
 */
function elapsedMs(t0) {
    return (Number(process.hrtime.bigint() - t0) / 1e6 || 0).toFixed(0) + ' ms';
}

/**
 * Prints a titled, indented block to the console.
 *
 * @param {string} title Section title.
 * @param {string[]} lines Lines to print under the title (already colorized if desired).
 */
function logBlock(title, lines) {
    console.log(colors.white(`\n[${title}]`));
    lines.forEach((l) => console.log('  ' + l));
}

/**
 * Creates a tap transform that calls `push(file)` for every file flowing through.
 *
 * @param {(file: import('vinyl')) => void} push Callback to observe files.
 * @returns {NodeJS.ReadWriteStream} Through2 passthrough.
 */
function collectFiles(push) {
    return through.obj(function (file, _, cb) {
        try {
            push(file);
        } catch {}
        cb(null, file);
    });
}

/**
 * Generates gulp streams that process Tabler SVG icons into the viewer resources.
 *
 * @param {Function} [onCopy] Optional callback invoked for every processed file.
 * @returns {NodeJS.ReadWriteStream[]} Streams (one per icon variant).
 */
function createIconStreams(onCopy) {
    if (!Array.isArray(tablerIconSources) || tablerIconSources.length === 0) {
        return [];
    }

    return tablerIconSources
        .map(({ variant, src, base }) => {
            if (!src) return null;

            const srcOpts = { allowEmpty: true };
            if (base) srcOpts.base = base;

            const destDir = variant ? joinPosix(iconOutputRoot, variant) : iconOutputRoot;
            let stream = gulp
                .src(src, srcOpts)
                .pipe(guard())
                .pipe(
                    svgmin({
                        plugins: [{ removeViewBox: false }],
                    })
                )
                .pipe(
                    through.obj((file, _enc, cb) => {
                        if (file.isBuffer()) {
                            const $ = cheerio.load(file.contents.toString(), { xmlMode: true });
                            const svg = $('svg');
                            if (svg.length) {
                                if (!svg.attr('id')) svg.attr('id', 'icon');
                                svg.removeAttr('width');
                                svg.removeAttr('height');
                                svg.attr('stroke-width', '');
                                file.contents = Buffer.from($.xml());
                            }
                        }
                        cb(null, file);
                    })
                );

            if (typeof onCopy === 'function') {
                stream = stream.pipe(collectFiles(onCopy));
            }

            return stream.pipe(gulp.dest(destDir));
        })
        .filter(Boolean);
}

/**
 * Processes Tabler SVG icons and writes them to `resources/icons`.
 *
 * @returns {Promise<void>|NodeJS.ReadWriteStream}
 */
function buildIcons() {
    const streams = createIconStreams();
    if (streams.length === 0) {
        return Promise.resolve();
    }

    return streams.length === 1 ? streams[0] : merge(streams);
}

/** Unified footer line for task summaries. */
function taskFooter(generated, copied, errors, started) {
    return colors.green('✓ ') + colors.white(`${generated} generated · ${copied} copied · ${errors} errors · `) + colors.magenta(elapsedMs(started));
}

const verovio = () => {
    return rollup({
        input: `${paths.jsModulesRoot}verovio/verovio.js`,
        plugins: [
            nodeResolve({
                browser: true,
                preferBuiltins: false,
                exportConditions: ['import', 'module', 'browser', 'default'],
            }),
            commonjs({
                include: ['node_modules/**'],
                ignoreDynamicRequires: true,
            }),
            cleanup(),
        ],
    }).then((bundle) => {
        return bundle.write({
            file: `${paths.jsDistRoot}verovio.js`,
            format: 'iife',
            sourcemap: true,
            plugins: [
                terser({
                    mangle: true,
                }),
            ],
        });
    });
};

/**
 * Compact task logger to avoid boilerplate in tasks.
 *
 * @param {Object} opts
 * @param {string}  opts.name        Task name for the section header.
 * @param {bigint}  opts.started     Monotonic start timestamp (from process.hrtime.bigint()).
 * @param {string=} opts.changed     Optional path of the file that triggered the run.
 * @param {string=} opts.src         Optional source glob/path to display.
 * @param {string[]=} opts.projOut   Project output file paths.
 * @param {string[]=} opts.deployOut Deployment output file paths.
 * @param {number=}  opts.genCount   Override for “generated” count (defaults to projOut.length).
 * @param {number=}  opts.copyCount  Override for “copied” count (defaults to deployOut.length).
 * @param {number=}  opts.errors     Number of errors (default: 0).
 * @param {string[]=} opts.extra     Extra lines to append to the log block.
 */
function logTask({ name, started, changed, src, projOut = [], deployOut = [], genCount, copyCount, errors = 0, extra = [] }) {
    const changedPath = typeof changed === 'string' ? changed : undefined;

    const lines = [`time: ${colors.gray(new Date().toLocaleTimeString('de-DE', { hour12: false }))}`];
    if (changedPath) {
        lines.push(`changed: ${colors.green(prettyPath(changedPath))}`);
    } else if (src) {
        lines.push(`src: ${colors.green(src)}`);
    }
    if (projOut.length) lines.push('→ project:', ...projOut.map((p) => '  • ' + colors.blue(prettyPath(p))));
    if (deployOut.length) lines.push('→ deploy:', ...deployOut.map((p) => '  • ' + colors.blue(prettyPath(p))));
    if (extra.length) lines.push(...extra);
    const gen = typeof genCount === 'number' ? genCount : projOut.length;
    const copy = typeof copyCount === 'number' ? copyCount : deployOut.length;
    lines.push(taskFooter(gen, copy, errors, started));
    logBlock(name, lines);
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Styles: LESS → CSS + (sourcemaps & autoprefixer)                     ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Compiles the main LESS entrypoint into a minified CSS bundle with sourcemaps.
 * Runs PostCSS Autoprefixer (toggle via GV_AUTOPREFIX / GV_APWARN).
 * Writes to project dist and mirrors into deployment (if target exists).
 *
 * @param {?string=} changedFilePath Optional path that triggered rebuild (for logging).
 * @returns {NodeJS.ReadWriteStream} Gulp pipeline.
 */
function buildStyles(changedFilePath = null) {
    requireDeploymentDir();
    const started = process.hrtime.bigint();
    const lessEntryFile = path.join(paths.lessRoot, 'constructor.less');

    const projectOutputs = [];
    const deployOutputs = [];

    const collectProjectOutputs = collectFiles((file) => {
        const base = path.resolve(paths.cssDistRoot);
        projectOutputs.push(path.join(base, path.basename(file.path)));
    });
    const collectDeployOutputs = collectFiles((file) => {
        const rel = toPosix(path.relative(paths.staticRoot, file.path));
        deployOutputs.push(path.join(DEPLOYMENT_DIR, rel));
    });

    return gulp
        .src(lessEntryFile, { allowEmpty: true })
        .pipe(guard())
        .pipe(sourcemaps.init())
        .pipe(less({ compress: true }))
        .pipe(postcss([...(ENABLE_AUTOPREFIX ? [autoprefixer()] : []), ...(SHOW_AP_WARNINGS ? [reporter({ clearReportedMessages: true, throwError: false })] : [])]))
        .pipe(header(banner))
        .pipe(rename('viewer.min.css'))
        .pipe(
            sourcemaps.write('.', {
                includeContent: true,
                sourceRoot: toPosix(path.relative(paths.cssDistRoot, paths.lessRoot)) || '.',
            })
        )


        .pipe(
            through.obj(function (file, enc, cb) {
                if (file.stat) {
                    file.stat.mtime = new Date();
                    file.stat.atime = new Date();
                }
                cb(null, file);
            })
        )

        .pipe(collectProjectOutputs)
        .pipe(gulp.dest(paths.cssDistRoot))

        .pipe(collectDeployOutputs)
        .pipe(safeDest('resources/css/dist'))

        .on('finish', () => {
            logTask({
                name: 'styles',
                started,
                changed: changedFilePath,
                src: lessEntryFile,
                projOut: projectOutputs,
                deployOut: deployOutputs,
            });
        });
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ JavaScript bundles                                                   ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 *  Additional Tasks to bundle es6 modules
 */
async function bundleModules() {
    const bundle = await rollup({
        input: paths.jsModulesRoot + 'modules.mjs',
    });

    await bundle.write({
        file: paths.jsModulesRoot + 'modules.js',
        format: 'iife',
    });
}

/**
 * Bundles both iife and es6 modules in javascript/dev/modules into viewer.min.js
 *
 * @param {?string=} changedFilePath Optional path that triggered rebuild (for logging).
 * @returns {NodeJS.ReadWriteStream} Gulp pipeline.
 */
function bundleViewerJS(changedFilePath = null) {
    requireDeploymentDir();
    const started = process.hrtime.bigint();
    const outProj = path.resolve(paths.jsDistRoot, 'viewer.min.js');
    const outDeploy = path.join(DEPLOYMENT_DIR, 'resources/javascript/dist/viewer.min.js');

    return gulp
        .src(
            [
                joinPosix(paths.jsModulesRoot, 'viewer', 'viewerJS.js'),
                joinPosix(paths.jsModulesRoot, 'viewer', 'viewerJS.helper.js'),
                joinPosix(paths.jsModulesRoot, 'viewer', 'viewerJS.*.js'),
                joinPosix(paths.jsModulesRoot, 'viewer', 'cardCatalog', 'viewerJS.cardCatalog.js'),
                joinPosix(paths.jsModulesRoot, 'viewer', 'cardCatalog', 'viewerJS.cardCatalog.*.js'),
                joinPosix(paths.jsModulesRoot, 'modules.js'),
                joinPosix(paths.jsModulesRoot, 'viewer', 'geoMap', 'viewerJS.geoMap.js'),
                joinPosix(paths.jsModulesRoot, 'viewer', 'geoMap', '*.js'),
                joinPosix(paths.jsModulesRoot, 'cms', 'cmsJS.js'),
                joinPosix(paths.jsModulesRoot, 'cms', 'cmsJS.*.js'),
                joinPosix(paths.jsModulesRoot, 'admin', 'adminJS.js'),
                joinPosix(paths.jsModulesRoot, 'admin', 'adminJS.*.js'),
                joinPosix(paths.jsModulesRoot, 'crowdsourcing', 'Crowdsourcing.js'),
                joinPosix(paths.jsModulesRoot, 'crowdsourcing', 'Crowdsourcing.Annotation.js'),
                joinPosix(paths.jsModulesRoot, 'crowdsourcing', 'Crowdsourcing.*.js'),
                // #15809 chart renderers — must come AFTER viewerJS.js so the IIFE in indexCharts can attach
                // its render functions to the namespace established by `var viewerJS = function(){...}()`.
                joinPosix(paths.jsModulesRoot, 'statistics', 'charts', '*.js'),
            ],
            { allowEmpty: true }
        )
        .pipe(guard())
        .pipe(concat('viewer.min.js'))
        .pipe(terser())
        .pipe(header(banner))
        .pipe(gulp.dest(paths.jsDistRoot))
        .pipe(safeDest('resources/javascript/dist'))
        .on('finish', () => {
            const deployOutputs = fs.existsSync(outDeploy) ? [outDeploy] : [];
            logTask({
                name: 'js_viewer',
                started,
                changed: changedFilePath,
                src: joinPosix(paths.jsModulesRoot, '{viewer,cms,admin,crowdsourcing}', '**', '*.js'),
                projOut: [outProj],
                deployOut: deployOutputs,
            });
        });
}

/**
 * Bundles browser support module into `browsersupport.min.js`.
 *
 * @param {?string=} changedFilePath Optional path that triggered rebuild (for logging).
 * @returns {NodeJS.ReadWriteStream} Gulp pipeline.
 */
function bundleBrowserSupportJS(changedFilePath = null) {
    requireDeploymentDir();
    const started = process.hrtime.bigint();
    const outProj = path.resolve(paths.jsDistRoot, 'browsersupport.min.js');
    const outDeploy = path.join(DEPLOYMENT_DIR, 'resources/javascript/dist/browsersupport.min.js');

    return gulp
        .src(joinPosix(paths.jsModulesRoot, 'browsersupport', 'browsersupport.js'), { allowEmpty: true })
        .pipe(guard())
        .pipe(concat('browsersupport.min.js'))
        .pipe(terser())
        .pipe(header(banner))
        .pipe(gulp.dest(paths.jsDistRoot))
        .pipe(safeDest('resources/javascript/dist'))
        .on('finish', () => {
            const deployOutputs = fs.existsSync(outDeploy) ? [outDeploy] : [];
            logTask({
                name: 'js_browser',
                started,
                changed: changedFilePath,
                src: joinPosix(paths.jsModulesRoot, 'browsersupport', 'browsersupport.js'),
                projOut: [outProj],
                deployOut: deployOutputs,
            });
        });
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Riot tags                                                            ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Compiles Riot `.tag` files into `riot-tags.js` and mirrors to deployment.
 *
 * @param {?string=} changedFilePath Optional path that triggered rebuild (for logging).
 * @returns {NodeJS.ReadWriteStream} Gulp pipeline.
 */
function compileRiotTags(changedFilePath = null) {
    requireDeploymentDir();
    const started = process.hrtime.bigint();
    const outProj = path.resolve(paths.jsDistRoot, 'riot-tags.js');
    const outDeploy = path.join(DEPLOYMENT_DIR, 'resources/javascript/dist/riot-tags.js');

    return gulp
        .src(joinPosix(paths.jsDevRoot, 'tags', '**', '*.tag'), { allowEmpty: true })
        .pipe(guard())
        .pipe(riot({ compact: true }))
        .pipe(concat('riot-tags.js'))
        .pipe(gulp.dest(paths.jsDistRoot))
        .pipe(safeDest('resources/javascript/dist'))
        .on('finish', () => {
            const deployOutputs = fs.existsSync(outDeploy) ? [outDeploy] : [];
            logTask({
                name: 'riotTags',
                started,
                changed: changedFilePath,
                src: joinPosix(paths.jsDevRoot, 'tags', '**', '*.tag'),
                projOut: [outProj],
                deployOut: deployOutputs,
            });
        });
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Copy third-party dependencies                                        ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Copies declared third-party JS/CSS assets defined in `depsPathsJS/CSS`.
 * Supports optional flattening and special rename for Masonry bundles.
 *
 * @returns {Promise<void>|NodeJS.ReadWriteStream} Merged stream or resolved promise.
 */
function copyDependencies() {
    const started = process.hrtime.bigint();
    const streams = [];
    let copied = 0;

    // JS
    depsPathsJS.forEach((def) => {
        const srcOpts = { cwd: def.cwd, allowEmpty: true };
        const resolvedCwd = def.cwd ? path.resolve(def.cwd) : null;
        if (def.base) {
            srcOpts.base = path.isAbsolute(def.base) ? def.base : resolvedCwd ? path.resolve(resolvedCwd, def.base) : path.resolve(def.base);
        } else if (resolvedCwd) {
            srcOpts.base = resolvedCwd;
        }

        let s = gulp.src(def.src, srcOpts).pipe(guard());
        if (def.flatten) s = s.pipe(rename({ dirname: '' }));

        const destNorm = toPosix(def.dest);
        if (destNorm && /(^|\/)masonry\/?$/.test(destNorm)) {
            s = s.pipe(
                rename((p) => {
                    if (p.basename === 'masonry.pkgd.min' && p.extname === '.js') {
                        p.basename = 'masonry.min';
                    }
                })
            );
        }

        streams.push(
            s
                .pipe(
                    collectFiles(() => {
                        copied++;
                    })
                )
                .pipe(gulp.dest(def.dest))
        );
    });

    // CSS
    depsPathsCSS.forEach((def) => {
        const srcOpts = { cwd: def.cwd, allowEmpty: true };
        const resolvedCwd = def.cwd ? path.resolve(def.cwd) : null;
        if (def.base) {
            srcOpts.base = path.isAbsolute(def.base) ? def.base : resolvedCwd ? path.resolve(resolvedCwd, def.base) : path.resolve(def.base);
        } else if (resolvedCwd) {
            srcOpts.base = resolvedCwd;
        }

        let s = gulp.src(def.src, srcOpts).pipe(guard());
        if (def.flatten) s = s.pipe(rename({ dirname: '' }));
        streams.push(
            s
                .pipe(
                    collectFiles(() => {
                        copied++;
                    })
                )
                .pipe(gulp.dest(def.dest))
        );
    });

    if (streams.length === 0) return Promise.resolve();

    return merge(streams).on('finish', () => {
        logTask({
            name: 'copy-deps',
            started,
            genCount: 0,
            copyCount: copied,
        });
    });
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Patch third-party bundles                                            ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Regenerates the patched ReplayWeb.page bundle from node_modules.
 * Runs right after copy-deps. Throws — and thus fails the task — when the
 * upstream markup no longer matches the patch anchor; see
 * gulp/replaywebpagePatch.js for what to do then.
 *
 * @returns {Promise<void>} Resolves once ui.js has been written.
 */
function patchReplayWebPage() {
    const started = process.hrtime.bigint();
    const { version, file, bytes } = replaywebpagePatch.generate();

    logTask({
        name: 'patch-replaywebpage',
        started,
        genCount: 1,
        copyCount: 0,
        projOut: [file],
        extra: [`replaywebpage@${version} (${Math.round(bytes / 1024)} KB)`],
    });

    return Promise.resolve();
}

/**
 * Regenerates the Bootstrap stylesheet from node_modules, with rem lengths scaled for the
 * viewer's 10px root font size. See gulp/bootstrapCss.js.
 *
 * @returns {Promise<void>} Resolves once the stylesheet has been written.
 */
function generateBootstrapCss() {
    const started = process.hrtime.bigint();
    const { version, file, bytes } = bootstrapCss.generate();

    logTask({
        name: 'bootstrap-css',
        started,
        genCount: 1,
        copyCount: 0,
        projOut: [file],
        extra: [`bootstrap@${version} (${Math.round(bytes / 1024)} KB)`],
    });

    return Promise.resolve();
}

/**
 * Replaces the vendored Voyager files with the release pinned in libs/voyager/voyager-release.json,
 * or with the release given as --release=X.Y.Z. See gulp/voyagerRelease.js.
 *
 * @returns {Promise<void>} Resolves once the files and the manifest have been written.
 */
async function updateVoyager() {
    const started = process.hrtime.bigint();
    const arg = process.argv.find((a) => a.startsWith('--release='));
    const result = await voyagerRelease.update({ release: arg ? arg.slice('--release='.length) : undefined });

    logTask({
        name: 'update-voyager',
        started,
        genCount: result.fileCount,
        copyCount: 0,
        projOut: [voyagerRelease.LIB_DIR],
        extra: [`voyager ${result.previousVersion} → ${result.version}`, `sha256 ${result.sha256}`],
    });
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Full project → deployment mirror (one-shot)                          ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Mirrors the entire `staticRoot` tree into the deployment directory (one-shot).
 * Intended for initial syncs; subsequent changes are handled by the watcher.
 *
 * @returns {NodeJS.ReadWriteStream} Gulp pipeline.
 */
function fullSync() {
    requireDeploymentDir();
    const started = process.hrtime.bigint();
    let copied = 0;
    const copiedEntries = VERBOSE_SYNC ? [] : null;

    return gulp
        .src(joinPosix(paths.staticRoot, '**', '*'), { dot: true, allowEmpty: true })
        .pipe(guard())
        .pipe(
            collectFiles((file) => {
                copied++;
                if (copiedEntries && file && typeof file.path === 'string' && !file.isDirectory()) {
                    const rel = toPosix(path.relative(paths.staticRoot, file.path));
                    const dst = joinPosix(DEPLOYMENT_DIR, rel);
                    copiedEntries.push({ src: rel, dst });
                }
            })
        )
        .pipe(gulp.dest(DEPLOYMENT_DIR))
        .on('finish', () => {
            logTask({
                name: 'sync-all',
                started,
                src: toPosix(path.resolve(paths.staticRoot)) + '/**/*',
                genCount: 0,
                copyCount: copied,
                extra: [
                    `dst: ${colors.blue(prettyPath(DEPLOYMENT_DIR))}`,
                    ...(copiedEntries ? copiedEntries.map(({ src, dst }) => `  • ${colors.green(src)} → ${colors.blue(dst)}`) : []),
                ],
            });
        });
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Java (Maven) helpers                                                 ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Resolves the Maven executable for a given project folder.
 * Prefers project-local wrapper (`mvnw`/`mvnw.cmd`) and falls back to system `mvn`.
 *
 * @param {string} cwd Project folder.
 * @returns {string} Executable path or command.
 */
function getMavenCmd(cwd) {
    const isWin = process.platform === 'win32';
    const wrapper = path.join(cwd, isWin ? 'mvnw.cmd' : 'mvnw');
    return fs.existsSync(wrapper) ? wrapper : isWin ? 'mvn.cmd' : 'mvn';
}

/**
 * Formats milliseconds into a compact human string.
 *
 * @param {number} ms Milliseconds.
 * @returns {string} e.g. "850 ms", "3.5 s", "2m 05s", "1h 03m".
 */
function fmt(ms) {
    if (ms < 1000) return `${Math.round(ms)} ms`;
    const s = ms / 1000;
    if (s < 60) return `${s.toFixed(s < 10 ? 2 : 1)} s`;
    const m = Math.floor(s / 60);
    const rs = Math.round(s - m * 60);
    if (m < 60) return `${m}m ${String(rs).padStart(2, '0')}s`;
    const h = Math.floor(m / 60);
    const mm = m % 60;
    return `${h}h ${String(mm).padStart(2, '0')}m`;
}

/**
 * Runs Maven in `cwd` with the given goals (e.g., `['install']`) and resolves
 * with the elapsed time in milliseconds. Maven's own output streams to the console.
 *
 * @param {string} cwd Working directory for Maven.
 * @param {string[]=} goals Maven goals (default: []).
 * @returns {Promise<number>} Elapsed time in milliseconds.
 */
function runMaven(cwd, goals = []) {
    return new Promise((resolve, reject) => {
        if (!cwd || !fs.existsSync(cwd)) return reject(new Error(`Directory does not exist: ${cwd}`));
        const cmd = getMavenCmd(cwd);
        const t0 = process.hrtime.bigint();
        const child = spawn(cmd, goals, { cwd, stdio: 'inherit' });
        child.on('close', (code) => {
            const ms = Number(process.hrtime.bigint() - t0) / 1e6;
            if (code === 0) resolve(ms);
            else reject(new Error(`maven exited with code ${code}`));
        });
    });
}

/**
 * Builds core (`install`), then packages theme (`package`) and prints a compact summary.
 *
 * @returns {Promise<void>} Resolves when both Maven invocations complete.
 */
async function java() {
    assertDirExists('CORE_DIR', CORE_DIR);
    assertDirExists('THEME_DIR', THEME_DIR);
    const tAll = process.hrtime.bigint();
    const coreMs = await runMaven(CORE_DIR, ['install']);
    const themeMs = await runMaven(THEME_DIR, ['package']);
    const totalMs = Number(process.hrtime.bigint() - tAll) / 1e6;
    log(colors.bold(`[java] core [install] ${colors.cyan(fmt(coreMs))} · theme [package] ${colors.cyan(fmt(themeMs))} · total ${colors.magenta(fmt(totalMs))}`));
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Watch mode                                                           ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Starts watchers for JS bundles, styles, Riot tags, and static assets.
 * Changes are rebuilt and mirrored into the deployment folder where applicable.
 */
function watchMode() {
    requireDeploymentDir();
    logBlock('watch', [`deploy: ${colors.blue(prettyPath(DEPLOYMENT_DIR))}`, colors.gray('watching for changes — run "npm run sync" for a full initial sync')]);
    // JS bundles
    gulp.watch([joinPosix(paths.jsModulesRoot, '{viewer,cms,admin,crowdsourcing}', '**', '*.js'), joinPosix(paths.jsModulesRoot, '**', '*.mjs')]).on('change', (p) => {
        bundleModules();
        bundleViewerJS(p);
    });

    // #15809: indexCharts.js is bundled into viewer.min.js, so a change rebuilds the viewer bundle.
    gulp.watch(joinPosix(paths.jsModulesRoot, 'statistics', 'charts', '*.js')).on('change', (p) => bundleViewerJS(p));
    gulp.watch(joinPosix(paths.jsModulesRoot, 'browsersupport', '**', '*.js')).on('change', (p) => bundleBrowserSupportJS(p));

    // Styles & tags
    const themePaths = tokenCheck.themePaths();
    gulp.watch(joinPosix(paths.lessRoot, '**', '*.less'), gulp.series(checkTokens, () => buildStyles()));
    // Theme findings are information only: no core rebuild, and the watcher never stops on them.
    if (themePaths.enabled) gulp.watch([joinPosix(themePaths.lessRoot, '**', '*.less'), joinPosix(themePaths.root, '**', '*.{xhtml,html,tag,js}')], reportThemeTokens);
    gulp.watch(joinPosix(paths.jsDevRoot, 'tags', '**', '*.tag')).on('change', (p) => compileRiotTags(p));

    // Static assets (no dist CSS/JS)
    const staticGlobs = [
        joinPosix(paths.staticRoot, '*.xhtml'),
        joinPosix(paths.staticRoot, '*.xml'),
        joinPosix(paths.staticRoot, '*.xls'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.xhtml'),
        joinPosix(paths.staticRoot, 'resources', 'includes', '**', '*.xhtml'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.html'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.jpg'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.jpeg'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.png'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.svg'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.gif'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.ico'),
        joinPosix(paths.staticRoot, 'resources', '**', '*.css'),
        '!' + joinPosix(paths.staticRoot, 'resources', 'css', 'dist', '**', '*.css'),
    ];

    const staticWatcher = gulp.watch(staticGlobs, {
        ignoreInitial: true,
        awaitWriteFinish: { stabilityThreshold: 200, pollInterval: 100 },
    });

    function mirrorStatic(filePath) {
        const started = process.hrtime.bigint();
        const rel = toPosix(path.relative(paths.staticRoot, filePath));
        const dst = path.join(DEPLOYMENT_DIR, rel);
        return gulp
            .src(filePath, { base: paths.staticRoot })
            .pipe(guard())
            .pipe(gulp.dest(DEPLOYMENT_DIR))
            .on('finish', () => {
                logTask({
                    name: 'static',
                    started,
                    changed: filePath,
                    src: rel,
                    projOut: [],
                    deployOut: [dst],
                    genCount: 0,
                    copyCount: 1,
                });
            });
    }

    staticWatcher.on('add', mirrorStatic);
    staticWatcher.on('change', mirrorStatic);
    staticWatcher.on('unlink', async (filePath) => {
        const rel = toPosix(path.relative(paths.staticRoot, filePath));
        const targetPath = path.join(DEPLOYMENT_DIR, rel);
        try {
            const { default: del } = await import('del');
            await del(targetPath, { force: true });
            logBlock('static', [`deleted: ${colors.green(filePath)}`, `dst: ${colors.blue(targetPath)}`, colors.yellow('• removed')]);
        } catch (err) {
            console.warn('[WARN] Could not delete file from deploy dir:', err.message);
        }
    });
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Debug helper                                                         ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Prints resolved directories and environment override hints.
 *
 * @param {Function} cb Gulp callback.
 */
function printTargets(cb) {
    const home = os.homedir();
    const exists = (p) => p && fs.existsSync(p);
    const pretty = (p) => (p ? toPosix(p.replace(home, '~')) : '(none)');
    const mark = (p) => (exists(p) ? colors.green('✓') : colors.red('✗'));
    const row = (label, p) => `${colors.white(label.padEnd(14))} ${mark(p)}  ${colors.blue(pretty(p))}`;

    logBlock('targets', [
        `platform: ${colors.cyan(process.platform)}  node: ${colors.cyan(process.version)}`,
        row('DEPLOYMENT_DIR', DEPLOYMENT_DIR),
        row('CORE_DIR', CORE_DIR),
        row('THEME_DIR', THEME_DIR),
        colors.gray('hint: GV_CORE_DIR / GV_THEME_DIR override repo detection'),
        colors.gray('      GV_VIEWER_CFG / GV_GULP_CFG override config paths'),
    ]);
    cb();
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Token check                                                          ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

/**
 * Reports token-layer violations and returns whether the check failed.
 * GV_THEME_LESS_ROOT points the theme contract at another theme's css/less directory (customer
 * theme updates); GV_THEMECHECK=0 runs the core rules only. A checked theme gets an HTML report
 * in target/token-check/; GV_TOKENCHECK_STEP=3 (or 2,3 or all) prints steps in the terminal as well.
 *
 * @returns {Promise<boolean>} Whether errors or stale baseline entries exist.
 */
async function reportTokens() {
    const result = await tokenCheck.runTokenCheck();
    const report = result.theme.status === 'checked' ? tokenReport.writeReport(result) : null;
    logBlock('check-tokens', tokenCheck.formatReport(result, { report }).split('\n'));
    return result.core.length > 0;
}

// Theme findings never fail anything; this task only prints the report.
async function reportThemeTokens() {
    await reportTokens();
}

async function checkTokens() {
    if (await reportTokens()) {
        const error = new Error('Build stopped. Fix the token issues listed above, then save again or rerun the command.');
        // Expected validation failures need the diagnostics, not a Gulp stack trace.
        // Unexpected exceptions still retain their stack for debugging.
        error.showStack = false;
        throw error;
    }
}

/**
 * Lists which token overrides of a theme still differ from the core defaults.
 * GV_THEME_LESS_ROOT points at the theme's css/less directory.
 */
async function themeTokens() {
    if (!process.env.GV_THEME_LESS_ROOT) throw new Error('GV_THEME_LESS_ROOT=<theme>/css/less is required');
    const rows = await themeTokenReport.themeTokenReport(process.env.GV_THEME_LESS_ROOT);
    logBlock('theme-tokens', themeTokenReport.formatThemeTokenReport(rows).split('\n'));
}

/* ╔══════════════════════════════════════════════════════════════════════╗
   ║ Task composition & exports                                           ║
   ╚══════════════════════════════════════════════════════════════════════╝ */

const buildJS = gulp.series(bundleModules, bundleViewerJS, bundleBrowserSupportJS, verovio);
const buildAll = gulp.series(gulp.parallel(buildStyles, buildJS, compileRiotTags));

exports.build = gulp.series(checkTokens, buildAll);
exports['check-tokens'] = checkTokens;
exports['theme-tokens'] = themeTokens;
exports.dev = watchMode;
// The order matters: patchReplayWebPage overwrites ui.js and must run AFTER
// copyDependencies, so the patch survives even if a merge reintroduces the
// ui.js entry in depsPaths. See gulp/replaywebpagePatch.js.
exports['copy-deps'] = gulp.series(copyDependencies, patchReplayWebPage, generateBootstrapCss);
exports['update-voyager'] = updateVoyager;
exports['sync-all'] = fullSync;
exports.target = printTargets;
exports.java = java;
exports.icons = buildIcons;

/* ── Task exports ────────────────────────────────────────────────────────────────────────────
   - npm run build      → token check, then styles, JS bundles, riot tags
   - npm run check:tokens → the six token sentences (gulp/tokenCheck/): core findings fail the task,
     theme findings go to target/token-check/<theme>.html (gulp/tokenCheck/report.js), the terminal sums them up
     GV_THEME_LESS_ROOT=<theme>/css/less picks the theme; GV_THEMECHECK=0 skips the theme
   - npm run theme:tokens → theme update report (gulp/tokenCheck/renames.js), needs GV_THEME_LESS_ROOT
   - npm run dev        → starts watchers (no initial full sync; run npm run sync separately if needed)
   - npm run copyDeps   → copies declared 3rd-party assets, then regenerates
                          the patched replaywebpage bundle (see gulp/replaywebpagePatch.js)
                          and the Bootstrap stylesheet (see gulp/bootstrapCss.js)
   - npm run update-voyager → re-extracts the pinned Voyager release into libs/voyager
                          (-- --release=X.Y.Z switches versions, see gulp/voyagerRelease.js)
   - npm run icons      → rebuilds Tabler SVG sprite assets
   - npm run sync       → one-shot full project → deploy mirror
   - npm run target     → prints resolved paths / env overrides
   - npm run java       → maven: core [install] + theme [package]
──────────────────────────────────────────────────────────────────────────────────────────────── */
