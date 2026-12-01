/**
 * Tests for the generated Bootstrap stylesheet (gulp/bootstrapCss.js): the
 * rem scaling, the viewer adjustments, and the shipped file against both the
 * generator and the sizes of the Themestr build the viewer used before.
 */
const fs = require('fs');
const path = require('path');
const postcss = require('postcss');
const bootstrapCss = require('../bootstrapCss');

// __dirname is <module>/gulp/__tests__; the module root is two levels up.
const moduleRoot = path.join(__dirname, '..', '..');

/** Minimal upstream stylesheet containing every rule the generator touches. */
function upstreamFixture(extra = '') {
    const rules = [...bootstrapCss.ADJUSTMENTS, ...bootstrapCss.UNSCALED].map(([selector, prop]) => `${selector}{${prop}:1rem}`);
    const removed = bootstrapCss.REMOVED.map((selector) => `${selector}{color:inherit}`);
    const rewritten = bootstrapCss.SELECTOR_REWRITES.map(([search]) => `${search}.form-control:not(:last-child){border-top-right-radius:0}`);
    return `/*! Bootstrap */${rules.join('')}${removed.join('')}${rewritten.join('')}${extra}\n/*# sourceMappingURL=bootstrap.min.css.map */`;
}

/** Collects the declarations of top-level rules as "selector|property" -> value, one entry per listed selector. */
function declarations(css) {
    const map = new Map();
    postcss.parse(css).walkRules((rule) => {
        if (rule.parent.type === 'root') {
            for (const selector of rule.selectors) {
                rule.walkDecls((decl) => map.set(`${selector}|${decl.prop}`, decl.value));
            }
        }
    });
    return map;
}

describe('bootstrapCss.scaleRem', function () {
    test('should multiply rem lengths by 1.6', function () {
        expect(bootstrapCss.scaleRem('.375rem .75rem')).toBe('0.6rem 1.2rem');
    });

    test('should scale negative lengths and lengths inside calc', function () {
        expect(bootstrapCss.scaleRem('calc(-2.25rem + 2px)')).toBe('calc(-3.6rem + 2px)');
    });

    test('should scale every length in a shadow', function () {
        expect(bootstrapCss.scaleRem('0 0 0 .2rem rgba(0,123,255,.25)')).toBe('0 0 0 0.32rem rgba(0,123,255,.25)');
    });

    test('should leave px, em and percentages untouched', function () {
        expect(bootstrapCss.scaleRem('calc(1.5em + 2px) 50%')).toBe('calc(1.5em + 2px) 50%');
    });

    test('should keep the important flag outside the value', function () {
        const css = bootstrapCss.generateCss(upstreamFixture('.mb-3{margin-bottom:1rem!important}'), '4.6.2');
        expect(css).toContain('.mb-3{margin-bottom:1.6rem!important}');
    });
});

describe('bootstrapCss.generateCss', function () {
    const generated = bootstrapCss.generateCss(upstreamFixture('.btn{padding:.375rem .75rem}@media (min-width:576px){.p-sm-3{padding:1rem!important}}'), '4.6.2');
    const decls = declarations(generated);

    test('should mark the stylesheet as generated and name the upstream version', function () {
        expect(generated.startsWith('/*! ' + bootstrapCss.BANNER_MARK)).toBe(true);
        expect(generated).toContain('bootstrap@4.6.2');
    });

    test('should keep the upstream license comment', function () {
        expect(generated).toContain('/*! Bootstrap */');
    });

    test('should drop the reference to the upstream source map', function () {
        expect(generated).not.toContain('sourceMappingURL');
    });

    test('should scale rules outside the adjustment lists, inside media queries too', function () {
        expect(decls.get('.btn|padding')).toBe('0.6rem 1.2rem');
        expect(generated).toContain('.p-sm-3{padding:1.6rem!important}');
    });

    test('should keep the unscaled declarations at their upstream value', function () {
        for (const [selector, prop] of bootstrapCss.UNSCALED) {
            expect(decls.get(`${selector.split(',')[0]}|${prop}`)).toBe('1rem');
        }
    });

    test('should apply the viewer adjustments', function () {
        for (const [selector, prop, value] of bootstrapCss.ADJUSTMENTS) {
            expect(decls.get(`${selector}|${prop}`)).toBe(value);
        }
    });

    test('should drop the removed rules', function () {
        for (const selector of bootstrapCss.REMOVED) {
            expect(decls.has(`${selector}|color`)).toBe(false);
        }
    });

    test('should fail when a rule to remove is missing upstream', function () {
        const withoutLinkReset = upstreamFixture().replace(`${bootstrapCss.REMOVED[0]}{color:inherit}`, '');
        expect(() => bootstrapCss.generateCss(withoutLinkReset, '4.6.2')).toThrow('to remove');
    });

    test('should rewrite the listed selector parts', function () {
        expect(generated).toContain('.input-group>.form-control:not(:last-child){border-top-right-radius:0}');
        expect(generated).not.toContain(':not(.has-validation)');
    });

    test('should fail when a selector to rewrite is missing upstream', function () {
        const withoutInputGroup = upstreamFixture().replace(bootstrapCss.SELECTOR_REWRITES[0][0], '.other>');
        expect(() => bootstrapCss.generateCss(withoutInputGroup, '4.6.2')).toThrow('no selector contains');
    });

    test('should fail when a rule of the adjustment lists is missing upstream', function () {
        const withoutFormControl = upstreamFixture().replace('.form-control{font-size:1rem}', '');
        expect(() => bootstrapCss.generateCss(withoutFormControl, '4.6.2')).toThrow('".form-control"');
    });
});

describe('shipped Bootstrap stylesheet', function () {
    const shipped = fs.readFileSync(path.join(moduleRoot, bootstrapCss.OUTPUT_FILE), 'utf8');

    test('should be exactly what the generator produces from the installed package', function () {
        const upstream = fs.readFileSync(path.join(moduleRoot, bootstrapCss.UPSTREAM_CSS), 'utf8');
        const version = JSON.parse(fs.readFileSync(path.join(moduleRoot, bootstrapCss.UPSTREAM_PKG), 'utf8')).version;

        expect(shipped).toBe(bootstrapCss.generateCss(upstream, version));
    });

    // Sizes of the Themestr build (Bootstrap 4.3.1) the viewer shipped before; viewer styles are tuned against them.
    test.each([
        ['body', 'font-size', '1.6rem'],
        ['body', 'line-height', '1.5'],
        ['.btn', 'padding', '0.6rem 1.2rem'],
        ['.btn', 'font-size', '1.6rem'],
        ['.btn', 'border-radius', '0.4rem'],
        ['.btn-sm', 'padding', '0.4rem 0.8rem'],
        ['.btn-lg', 'font-size', '2rem'],
        ['.form-control', 'height', 'calc(1.5em + 1.2rem + 2px)'],
        ['.form-control', 'padding', '0.6rem 1.2rem'],
        ['.form-control', 'font-size', '1.4rem'],
        ['.form-group', 'margin-bottom', '1.6rem'],
        ['.custom-control', 'padding-left', '4rem'],
        ['.custom-control', 'min-height', '2.4rem'],
        ['.custom-switch', 'padding-left', '5.2rem'],
        ['h1', 'font-size', '4rem'],
        ['legend', 'font-size', '1.5rem'],
        ['.modal-body', 'padding', '1.6rem'],
        ['.modal-dialog', 'margin', '0.8rem'],
        ['.tooltip', 'font-size', '1.4rem'],
        ['.tooltip-inner', 'padding', '0.4rem 0.8rem'],
        ['.popover', 'font-size', '1.4rem'],
        ['.popover-body', 'padding', '0.8rem 1.2rem'],
        ['.toast', 'font-size', '.875rem'],
        ['.row', 'margin-right', '-15px'],
        ['.input-group-text', 'padding', '0.6rem 1.2rem'],
        ['.dropdown-item', 'padding', '0.4rem 2.4rem'],
        ['.alert', 'padding', '1.2rem 2rem'],
        ['.nav-link', 'padding', '0.8rem 1.6rem'],
    ])('should keep %s %s at %s', function (selector, prop, value) {
        expect(declarations(shipped).get(`${selector}|${prop}`)).toBe(value);
    });
});
