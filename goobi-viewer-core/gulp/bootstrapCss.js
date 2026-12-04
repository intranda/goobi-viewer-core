/*
Generator for the Bootstrap stylesheet the viewer ships.

WHY THE CSS IS GENERATED
------------------------
The viewer sets html { font-size: 62.5% } (layout/general.less), so 1rem is
10px. Bootstrap is designed for 1rem = 16px, and its stock stylesheet would
render every rem-based size at 62.5 % on viewer pages. The shipped stylesheet
is therefore derived from bootstrap/dist/css/bootstrap.min.css by multiplying
every rem length in a declaration by 1.6, which restores Bootstrap's sizes in
pixels. After scaling, ADJUSTMENTS sets a few values the viewer deliberately
deviates from Bootstrap with: a smaller form control font, a wider gap between
custom checkboxes, radios and switches and their labels, and a modal footer
padding that keeps buttons 16px from the edge despite their margins.

UNSCALED lists the declarations that keep their upstream rem values. They are
literals in Bootstrap's Sass rather than variables, and the stylesheet the
viewer shipped before (a Themestr.app build that scaled the Sass variables)
left them as they are; viewer styles were tuned against those sizes.

REMOVED lists rules that are dropped. Bootstrap's reset for links without href
and class (color: inherit) outranks the viewer's link colours, e.g. on language
tabs rendered as plain <a> elements.

SELECTOR_REWRITES shortens selectors back to the specificity the viewer styles
were written against. Bootstrap 4.6 qualifies the input group corner rules with
:not(.has-validation), which the viewer does not use; the extra class would
otherwise square off the rounded search field in the page header.

The generated file must not be edited by hand; it is overwritten on every
copyDeps run. It is a tracked artifact because CI builds the WAR without Node.

HOW TO UPDATE BOOTSTRAP
-----------------------
  1. bump the version in package.json
  2. npm install
  3. npm run copyDeps   -> copies the JS bundle, regenerates the stylesheet
  4. npm test           -> verifies the shipped file matches the generator
  5. compare admin and public pages before and after the update

IF THE BUILD FAILS HERE
-----------------------
An ADJUSTMENTS, UNSCALED, REMOVED or SELECTOR_REWRITES entry no longer finds
its rule, property or selector, so upstream renamed or restructured it. Look
the selector up in the new bootstrap.css, adapt the entry, re-run
npm run copyDeps and review the diff.
*/
const fs = require('fs');
const path = require('path');
const postcss = require('postcss');

const ROOT_FONT_SCALE = 1.6;

// Values after scaling: [selector, property, value].
const ADJUSTMENTS = [
    ['.form-control', 'font-size', '1.4rem'],
    ['.custom-control', 'padding-left', '4rem'],
    ['.custom-control-label::before', 'left', '-4rem'],
    ['.custom-control-label::after', 'left', '-4rem'],
    ['.custom-switch', 'padding-left', '5.2rem'],
    ['.custom-switch .custom-control-label::before', 'left', '-5.2rem'],
    ['.custom-switch .custom-control-label::after', 'left', 'calc(-5.2rem + 2px)'],
    // children of .modal-footer carry an unscaled .25rem margin, see UNSCALED
    ['.modal-footer', 'padding', '1.35rem'],
];

// Rules dropped from the upstream stylesheet: exact selectors of top-level rules.
const REMOVED = ['a:not([href]):not([class])', 'a:not([href]):not([class]):hover'];

// Substrings replaced in every selector: [search, replacement].
const SELECTOR_REWRITES = [['.input-group:not(.has-validation)>', '.input-group>']];

// Declarations kept at their upstream rem values: [selector, property].
const UNSCALED = [
    ['address', 'margin-bottom'],
    ['dl,ol,ul', 'margin-bottom'],
    ['dd', 'margin-bottom'],
    ['blockquote', 'margin'],
    ['pre', 'margin-bottom'],
    ['figure', 'margin'],
    ['legend', 'margin-bottom'],
    ['legend', 'font-size'],
    ['.valid-tooltip', 'margin-top'],
    ['.invalid-tooltip', 'margin-top'],
    ['.toast', 'font-size'],
    ['.toast', 'box-shadow'],
    ['.toast', 'border-radius'],
    ['.toast:not(:last-child)', 'margin-bottom'],
    ['.toast-header', 'padding'],
    ['.toast-body', 'padding'],
    ['.spinner-border', 'width'],
    ['.spinner-border', 'height'],
    ['.spinner-border-sm', 'width'],
    ['.spinner-border-sm', 'height'],
    ['.spinner-grow', 'width'],
    ['.spinner-grow', 'height'],
    ['.spinner-grow-sm', 'width'],
    ['.spinner-grow-sm', 'height'],
    ['.modal-footer>*', 'margin'],
    ['.rounded-pill', 'border-radius'],
];

const UPSTREAM_DIR = 'node_modules/bootstrap';
const UPSTREAM_CSS = UPSTREAM_DIR + '/dist/css/bootstrap.min.css';
const UPSTREAM_PKG = UPSTREAM_DIR + '/package.json';
const OUTPUT_FILE = 'src/main/resources/META-INF/resources/resources/css/libs/bs/bootstrap.min.css';

const BANNER_MARK = 'GENERATED FILE - DO NOT EDIT';

const REM = /(-?(?:\d+\.?\d*|\.\d+))rem\b/g;

/**
 * Multiplies every rem length in a CSS value by the root font scale.
 *
 * @param {string} value CSS value, e.g. "0 0 0 .2rem rgba(0,123,255,.25)".
 * @returns {string} The value with scaled rem lengths.
 */
function scaleRem(value) {
    return value.replace(REM, (match, number) => {
        const scaled = Math.round(parseFloat(number) * ROOT_FONT_SCALE * 10000) / 10000;
        return scaled + 'rem';
    });
}

/**
 * Builds the notice prepended to the generated stylesheet.
 *
 * @param {string} version Upstream package version.
 * @returns {string} Block comment, newline-terminated.
 */
function buildBanner(version) {
    return (
        `/*! ${BANNER_MARK}\n` +
        `    Source: bootstrap@${version} (${UPSTREAM_CSS})\n` +
        `    Generator: gulp/bootstrapCss.js  (npm run copyDeps)\n` +
        `    rem lengths scaled by ${ROOT_FONT_SCALE} for the viewer's 10px root font size. */\n`
    );
}

/**
 * Derives the viewer stylesheet from the upstream Bootstrap stylesheet.
 *
 * @param {string} source Contents of the upstream bootstrap.min.css.
 * @param {string} version Upstream package version, for the banner.
 * @returns {string} Generated stylesheet including the banner.
 * @throws {Error} If an adjustment does not find exactly one declaration to change.
 */
function generateCss(source, version) {
    const root = postcss.parse(source);
    // The upstream source map does not describe the generated file and is not shipped.
    root.walkComments((comment) => {
        if (comment.text.startsWith('# sourceMappingURL=')) {
            comment.remove();
        }
    });
    for (const selector of REMOVED) {
        const rules = [];
        root.walkRules((rule) => {
            if (rule.parent.type === 'root' && rule.selector === selector) {
                rules.push(rule);
            }
        });
        if (rules.length !== 1) {
            throw new Error(
                `bootstrap css: expected one top-level "${selector}" rule to remove, found ${rules.length}. ` +
                    'See "IF THE BUILD FAILS HERE" in the header of gulp/bootstrapCss.js.'
            );
        }
        rules[0].remove();
    }

    for (const [search, replacement] of SELECTOR_REWRITES) {
        let hits = 0;
        root.walkRules((rule) => {
            if (rule.selector.includes(search)) {
                rule.selector = rule.selector.split(search).join(replacement);
                hits++;
            }
        });
        if (hits === 0) {
            throw new Error(
                `bootstrap css: no selector contains "${search}" any more. ` +
                    'See "IF THE BUILD FAILS HERE" in the header of gulp/bootstrapCss.js.'
            );
        }
    }

    const unscaled = new Set(UNSCALED.map(([selector, prop]) => findDeclaration(root, selector, prop)));
    root.walkDecls((decl) => {
        if (!unscaled.has(decl)) {
            decl.value = scaleRem(decl.value);
        }
    });

    for (const [selector, prop, value] of ADJUSTMENTS) {
        findDeclaration(root, selector, prop).value = value;
    }

    return buildBanner(version) + root.toString();
}

/**
 * Finds the declaration of a property in the top-level rule with the given selector.
 *
 * @param {import('postcss').Root} root Parsed stylesheet.
 * @param {string} selector Exact selector of a rule outside any at-rule.
 * @param {string} prop Property name.
 * @returns {import('postcss').Declaration} The declaration.
 * @throws {Error} If there is not exactly one such declaration.
 */
function findDeclaration(root, selector, prop) {
    const decls = [];
    root.walkRules((rule) => {
        if (rule.parent.type === 'root' && rule.selector === selector) {
            rule.walkDecls(prop, (decl) => decls.push(decl));
        }
    });
    if (decls.length !== 1) {
        throw new Error(
            `bootstrap css: expected one "${prop}" in a top-level "${selector}" rule, found ${decls.length}. ` +
                'See "IF THE BUILD FAILS HERE" in the header of gulp/bootstrapCss.js.'
        );
    }
    return decls[0];
}

/**
 * Reads the upstream stylesheet, derives the viewer stylesheet and writes it.
 *
 * @returns {{version: string, file: string, bytes: number}} Result summary for logging.
 * @throws {Error} If node_modules is missing or an adjustment cannot be applied.
 */
function generate() {
    if (!fs.existsSync(UPSTREAM_CSS)) {
        throw new Error(`bootstrap css: ${UPSTREAM_CSS} not found — run npm install first.`);
    }

    const version = JSON.parse(fs.readFileSync(UPSTREAM_PKG, 'utf8')).version;
    const css = generateCss(fs.readFileSync(UPSTREAM_CSS, 'utf8'), version);

    fs.mkdirSync(path.dirname(OUTPUT_FILE), { recursive: true });
    fs.writeFileSync(OUTPUT_FILE, css);

    return { version, file: OUTPUT_FILE, bytes: Buffer.byteLength(css) };
}

module.exports = {
    ADJUSTMENTS,
    UNSCALED,
    REMOVED,
    SELECTOR_REWRITES,
    BANNER_MARK,
    OUTPUT_FILE,
    UPSTREAM_CSS,
    UPSTREAM_PKG,
    scaleRem,
    generateCss,
    generate,
};
