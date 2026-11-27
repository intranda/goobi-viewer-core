/**
 * Tests for the riot tag tags/slider/slide_default.tag: the slide image always carries an alt attribute.
 *
 * The tag source is compiled with riot-compiler and its script function is run
 * against a minimal mock tag context (see thumbnails.tag.test.js).
 */

const fs = require('fs');
const path = require('path');
const compiler = require('riot-compiler');

const TAG_PATH = path.resolve(__dirname, '../slider/slide_default.tag');

let template;
let scriptFn;

beforeAll(() => {
    const source = fs.readFileSync(TAG_PATH, 'utf-8');
    const compiled = compiler.compile(source);
    const riotStub = {
        tag2: (name, tmpl, css, attrs, fn) => {
            template = tmpl;
            scriptFn = fn;
        },
    };
    new Function('riot', compiled)(riotStub);
});

/** Creates a tag context with the given opts, runs the tag script on it and mounts it. */
function mountTag(opts = {}) {
    const lifecycle = {};
    const refs = { image: document.createElement('img'), description: document.createElement('p') };
    const ctx = { opts, refs, on: (name, handler) => (lifecycle[name] = handler) };
    scriptFn.call(ctx, opts);
    lifecycle.mount();
    return ctx;
}

describe('slide_default.tag', () => {
    test('the image carries an empty alt before the tag is mounted and is reachable for the script', () => {
        expect(template).toMatch(/<img[^>]* alt=""/);
        expect(template).toMatch(/<img[^>]* ref="image"/);
    });

    test('an image without alternative text keeps an empty alt', () => {
        const { refs } = mountTag({ label: 'Title' });
        expect(refs.image.getAttribute('alt')).toBe('');
    });

    test('the alternative text of the slide becomes the alt of the image', () => {
        const { refs } = mountTag({ label: 'Title', alttext: 'A group at a table' });
        expect(refs.image.getAttribute('alt')).toBe('A group at a table');
    });

    test('the description is still written as markup', () => {
        const { refs } = mountTag({ description: 'From the <em>collection</em>' });
        expect(refs.description.querySelector('em').textContent).toBe('collection');
    });
});
