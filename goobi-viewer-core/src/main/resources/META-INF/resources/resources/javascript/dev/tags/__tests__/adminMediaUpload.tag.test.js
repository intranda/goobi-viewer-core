/**
 * Tests for the upload logic of the riot tag tags/adminMediaUpload.tag.
 *
 * The tag source is compiled with riot-compiler; the script function passed to
 * `riot.tag2` is captured and executed against a minimal mock tag context, see
 * thumbnails.tag.test.js.
 */

const fs = require('fs');
const path = require('path');
const compiler = require('riot-compiler');

const TAG_PATH = path.resolve(__dirname, '../adminMediaUpload.tag');

let scriptFn;

beforeAll(() => {
    const source = fs.readFileSync(TAG_PATH, 'utf-8');
    const compiled = compiler.compile(source);
    const riotStub = {
        tag2: (name, tmpl, css, attrs, fn) => {
            scriptFn = fn;
        },
    };
    new Function('riot', compiled)(riotStub);
});

/** Creates a fresh tag context with the given opts and runs the tag script on it. */
function createTag(opts = {}) {
    const ctx = {
        opts,
        refs: {},
        on: () => {},
        update: () => {},
    };
    scriptFn.call(ctx, opts);
    return ctx;
}

describe('adminMediaUpload.tag', () => {
    describe('uploadFile', () => {
        afterEach(() => {
            delete global.fetch;
        });

        test.each([['Bericht (final), a&b.pdf'], ["l'image 50%+ü.jpg"], ['a b+c.png']])('should encode the file name of the existence check exactly once for %s', async (name) => {
            global.fetch = jest.fn(() => Promise.reject(new Error('stop')));
            const tag = createTag({ postUrl: 'https://viewer.example/api/v1/cms/media/files/', msg: {} });
            tag.files = [{ name }];
            tag.displayFiles = [{ name, completed: 0 }];

            await tag.uploadFile(0).catch(() => {});

            const url = global.fetch.mock.calls[0][0];
            const segment = url.substring('https://viewer.example/api/v1/cms/media/files/'.length);
            expect(segment).not.toMatch(/[ +/]/u);
            // The media file resolution decodes the name once like a form value
            expect(decodeURIComponent(segment.replace(/\+/g, ' '))).toBe(name);
        });
    });
});
