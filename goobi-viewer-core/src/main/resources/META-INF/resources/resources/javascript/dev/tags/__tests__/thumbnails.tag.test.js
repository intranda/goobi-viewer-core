/**
 * Tests for the accessibility logic of the riot tag tags/thumbnails.tag.
 *
 * Riot tag scripts use riot's method shorthand (`getAriaLabel(canvas, index) {...}`
 * on statement level), which is not valid plain JavaScript. The tag source is
 * therefore compiled with riot-compiler first; the compiled output calls
 * `riot.tag2(name, tmpl, css, attrs, scriptFn)`, from which the script function
 * is captured and executed against a minimal mock tag context. The tag methods
 * are then available on that context for direct unit testing.
 */

const fs = require('fs');
const path = require('path');
const compiler = require('riot-compiler');

const TAG_PATH = path.resolve(__dirname, '../thumbnails.tag');

global.viewerJS = {
    isString: (v) => typeof v === 'string',
    iiif: {
        getValue: (v) => v,
        getId: (v) => (typeof v === 'string' ? v : v && v.id),
    },
};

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
    const handlers = {};
    const ctx = {
        opts,
        refs: {},
        handlers,
        on: (event, handler) => {
            handlers[event] = handler;
        },
    };
    scriptFn.call(ctx, opts);
    return ctx;
}

/** Creates a fake riot event as passed to handlers inside an each-loop. */
function createEvent(props = {}) {
    return Object.assign({ item: { canvas: {}, index: 0 }, preventDefault: jest.fn() }, props);
}

const CANVAS_WITH_HOMEPAGE = { homepage: [{ id: 'http://example.com/image/1/' }] };

describe('thumbnails.tag', () => {
    describe('getAriaLabel', () => {
        test('should return the canvas label when present', () => {
            const tag = createTag();
            expect(tag.getAriaLabel({ label: 'First page' }, 0)).toBe('First page');
        });

        test('should trim the canvas label', () => {
            const tag = createTag();
            expect(tag.getAriaLabel({ label: '  First page  ' }, 0)).toBe('First page');
        });

        test.each([
            ['empty label', { label: '' }],
            ['whitespace-only label', { label: '   ' }],
            ['missing label', {}],
            ['label without letters or digits', { label: ' - ' }],
        ])('should fall back to the 1-based page number for %s', (_, canvas) => {
            const tag = createTag();
            expect(tag.getAriaLabel(canvas, 4)).toBe('5');
        });

        test('should not throw on non-string label values from malformed manifests', () => {
            const tag = createTag();
            expect(tag.getAriaLabel({ label: { broken: true } }, 2)).toBe('3');
        });

        test('should prefix the page number fallback with the translated opts.msg.page', () => {
            const tag = createTag({ msg: { page: 'Page' } });
            expect(tag.getAriaLabel({}, 4)).toBe('Page 5');
        });

        test('should prefix a page label without letters with opts.msg.page', () => {
            const tag = createTag({ msg: { page: 'Page' } });
            expect(tag.getAriaLabel({ label: '12' }, 0)).toBe('Page 12');
        });

        test('should keep a page label with letters as it is', () => {
            const tag = createTag({ msg: { page: 'Page' } });
            expect(tag.getAriaLabel({ label: '1r' }, 0)).toBe('1r');
        });

        test('should keep a structure element label of digits only, as it is no page number', () => {
            const tag = createTag({ msg: { page: 'Page' } });
            tag.type = 'structures';
            expect(tag.getAriaLabel({ label: '690' }, 0)).toBe('690');
        });
    });

    describe('needsKeyboardFocus', () => {
        test('should be true without href but with actionlistener', () => {
            const tag = createTag({ actionlistener: { next: jest.fn() } });
            expect(tag.needsKeyboardFocus({})).toBe(true);
        });

        test('should be false when the canvas has a homepage link', () => {
            const tag = createTag({ actionlistener: { next: jest.fn() } });
            expect(tag.needsKeyboardFocus(CANVAS_WITH_HOMEPAGE)).toBe(false);
        });

        test('should be false without actionlistener (element would be focusable but dead)', () => {
            const tag = createTag();
            expect(tag.needsKeyboardFocus({})).toBe(false);
        });

        test('should respect a custom opts.link callback', () => {
            const tag = createTag({ actionlistener: { next: jest.fn() }, link: () => undefined });
            expect(tag.needsKeyboardFocus(CANVAS_WITH_HOMEPAGE)).toBe(true);
        });
    });

    describe('handleClickOnImage', () => {
        test('should notify the actionlistener and prevent link navigation', () => {
            const next = jest.fn();
            const tag = createTag({ actionlistener: { next } });
            const event = createEvent({ item: { canvas: {}, index: 2 } });

            tag.handleClickOnImage(event);

            expect(next).toHaveBeenCalledWith({ action: 'clickImage', value: 2 });
            expect(event.preventDefault).toHaveBeenCalled();
            expect(event.preventUpdate).toBe(true);
        });

        test('should keep native navigation without actionlistener', () => {
            const tag = createTag();
            const event = createEvent();

            tag.handleClickOnImage(event);

            expect(event.preventDefault).not.toHaveBeenCalled();
            expect(event.preventUpdate).toBe(true);
        });

        test.each([['ctrlKey'], ['metaKey'], ['shiftKey']])('should keep the browser default for %s-modified clicks (open in new tab)', (modifier) => {
            const next = jest.fn();
            const tag = createTag({ actionlistener: { next } });
            const event = createEvent({ [modifier]: true });

            tag.handleClickOnImage(event);

            expect(next).not.toHaveBeenCalled();
            expect(event.preventDefault).not.toHaveBeenCalled();
            expect(event.preventUpdate).toBe(true);
        });
    });

    describe('handleKeydownOnImage', () => {
        test('should activate a link without href on Enter', () => {
            const next = jest.fn();
            const tag = createTag({ actionlistener: { next } });
            const event = createEvent({ key: 'Enter', item: { canvas: {}, index: 3 } });

            tag.handleKeydownOnImage(event);

            expect(event.preventDefault).toHaveBeenCalled();
            expect(next).toHaveBeenCalledWith({ action: 'clickImage', value: 3 });
        });

        test('should leave links with a real href to native Enter handling', () => {
            const next = jest.fn();
            const tag = createTag({ actionlistener: { next } });
            const event = createEvent({ key: 'Enter', item: { canvas: CANVAS_WITH_HOMEPAGE, index: 0 } });

            tag.handleKeydownOnImage(event);

            expect(event.preventDefault).not.toHaveBeenCalled();
            expect(next).not.toHaveBeenCalled();
            expect(event.preventUpdate).toBe(true);
        });

        test('should not activate on Space (link semantics: Enter only)', () => {
            const next = jest.fn();
            const tag = createTag({ actionlistener: { next } });
            const event = createEvent({ key: ' ' });

            tag.handleKeydownOnImage(event);

            expect(event.preventDefault).not.toHaveBeenCalled();
            expect(next).not.toHaveBeenCalled();
            expect(event.preventUpdate).toBe(true);
        });

        test('should not block other keys like Tab', () => {
            const tag = createTag({ actionlistener: { next: jest.fn() } });
            const event = createEvent({ key: 'Tab' });

            tag.handleKeydownOnImage(event);

            expect(event.preventDefault).not.toHaveBeenCalled();
            expect(event.preventUpdate).toBe(true);
        });

        test('should always prevent the riot auto-update', () => {
            const tag = createTag({ actionlistener: { next: jest.fn() } });
            const event = createEvent({ key: 'Enter' });

            tag.handleKeydownOnImage(event);

            expect(event.preventUpdate).toBe(true);
        });
    });

    describe('batches', () => {
        const ITEMS = Array.from({ length: 5 }, (_, i) => ({ label: `Page ${i + 1}` }));

        beforeEach(() => {
            global.IntersectionObserver = class {
                observe() {}
                disconnect() {}
            };
        });

        afterEach(() => {
            delete global.IntersectionObserver;
        });

        /** Creates a tag whose update() is a spy, as createThumbnails and loadNextBatch call it. */
        function createBatchTag(opts) {
            const tag = createTag(opts);
            tag.update = jest.fn();
            return tag;
        }

        test('should render all items at once without batchsize', () => {
            const tag = createBatchTag({});

            tag.createThumbnails(ITEMS);

            expect(tag.thumbnails).toHaveLength(5);
            expect(tag.hasMoreThumbnails()).toBe(false);
        });

        test('should render only the first batch with batchsize', () => {
            const tag = createBatchTag({ batchsize: 2 });

            tag.createThumbnails(ITEMS);

            expect(tag.thumbnails).toEqual(ITEMS.slice(0, 2));
            expect(tag.hasMoreThumbnails()).toBe(true);
        });

        test('should append the next batch until all items are rendered', () => {
            const tag = createBatchTag({ batchsize: 2 });
            tag.createThumbnails(ITEMS);

            tag.loadNextBatch();
            expect(tag.thumbnails).toEqual(ITEMS.slice(0, 4));

            tag.loadNextBatch();
            expect(tag.thumbnails).toEqual(ITEMS);
            expect(tag.hasMoreThumbnails()).toBe(false);

            tag.update.mockClear();
            tag.loadNextBatch();
            expect(tag.update).not.toHaveBeenCalled();
        });

        test('should render all items at once where the browser lacks IntersectionObserver', () => {
            delete global.IntersectionObserver;
            const tag = createBatchTag({ batchsize: 2 });

            tag.createThumbnails(ITEMS);

            expect(tag.thumbnails).toHaveLength(5);
        });
    });

    describe('observing the end of the list', () => {
        let observers;

        beforeEach(() => {
            observers = [];
            global.IntersectionObserver = class {
                constructor(callback, options) {
                    this.callback = callback;
                    this.root = options.root || null;
                    this.observe = jest.fn();
                    this.disconnect = jest.fn();
                    observers.push(this);
                }
            };
        });

        afterEach(() => {
            delete global.IntersectionObserver;
            document.body.innerHTML = '';
        });

        /** Creates a batching tag whose element scrolls itself with overflowY auto. */
        function createObservedTag(overflowY) {
            const tag = createTag({ batchsize: 2 });
            tag.root = document.createElement('div');
            tag.root.style.overflowY = overflowY;
            document.body.appendChild(tag.root);
            tag.refs.sentinel = document.createElement('div');
            tag.update = jest.fn();
            return tag;
        }

        test('should observe inside the list where the list scrolls itself', () => {
            const tag = createObservedTag('auto');

            tag.observeSentinel();

            expect(observers).toHaveLength(1);
            expect(observers[0].root).toBe(tag.root);
            expect(observers[0].observe).toHaveBeenCalledWith(tag.refs.sentinel);
        });

        test('should observe the viewport where the list does not scroll itself', () => {
            const tag = createObservedTag('visible');

            tag.observeSentinel();

            expect(observers[0].root).toBeNull();
        });

        test('should keep the observer until the list starts or stops scrolling itself', () => {
            const tag = createObservedTag('auto');

            tag.observeSentinel();
            tag.observeSentinel();
            expect(observers).toHaveLength(1);

            tag.root.style.overflowY = 'visible';
            tag.observeSentinel();
            expect(observers).toHaveLength(2);
            expect(observers[0].disconnect).toHaveBeenCalled();
        });

        test('should render the next batch only when the end of the list comes into view', () => {
            const tag = createObservedTag('auto');
            tag.createThumbnails([{}, {}, {}]);
            tag.observeSentinel();

            observers[0].callback([{ isIntersecting: false }]);
            expect(tag.thumbnails).toHaveLength(2);

            observers[0].callback([{ isIntersecting: true }]);
            expect(tag.thumbnails).toHaveLength(3);
        });

        test('should stop observing when the tag is unmounted', () => {
            const tag = createObservedTag('auto');
            tag.observeSentinel();

            tag.handlers.unmount();

            expect(observers[0].disconnect).toHaveBeenCalled();
        });
    });

    describe('handleFocusIn', () => {
        beforeEach(() => {
            global.IntersectionObserver = class {
                observe() {}
                disconnect() {}
            };
        });

        afterEach(() => {
            delete global.IntersectionObserver;
        });

        /** Creates a batching tag with two rendered thumbnails of three. */
        function createFocusTag() {
            const tag = createTag({ batchsize: 2 });
            tag.update = jest.fn();
            tag.createThumbnails([{}, {}, {}]);
            tag.root = document.createElement('div');
            tag.root.innerHTML = '<div class="thumbnails-image-wrapper"><a href="#1"></a></div><div class="thumbnails-image-wrapper"><a href="#2"></a></div>';
            return tag;
        }

        test('should render the next batch when focus reaches the last thumbnail', () => {
            const tag = createFocusTag();

            tag.handleFocusIn({ target: tag.root.querySelectorAll('a')[1] });

            expect(tag.thumbnails).toHaveLength(3);
        });

        test('should not render the next batch while focus is on an earlier thumbnail', () => {
            const tag = createFocusTag();

            tag.handleFocusIn({ target: tag.root.querySelectorAll('a')[0] });

            expect(tag.thumbnails).toHaveLength(2);
        });

        test('should stop reacting to focus once the tag is unmounted', () => {
            const tag = createTag({ batchsize: 2, source: { items: [{}, {}, {}] } });
            tag.update = jest.fn();
            tag.root = document.createElement('div');
            tag.handlers.mount();
            tag.root.innerHTML = '<div class="thumbnails-image-wrapper"><a href="#1"></a></div><div class="thumbnails-image-wrapper"><a href="#2"></a></div>';

            tag.handlers.unmount();
            tag.root.querySelectorAll('a')[1].dispatchEvent(new FocusEvent('focusin', { bubbles: true }));

            expect(tag.thumbnails).toHaveLength(2);
        });
    });

    describe('registerThumbnails', () => {
        afterEach(() => {
            delete global.viewerJS.thumbnailLoader;
        });

        test('should hand each image to the thumbnail loader only once', () => {
            const load = jest.fn();
            global.viewerJS.thumbnailLoader = { load };
            const tag = createTag();
            tag.root = document.createElement('div');
            tag.root.innerHTML = '<img data-viewer-thumbnail="thumbnail"><img data-viewer-thumbnail="thumbnail">';

            tag.registerThumbnails();
            tag.root.insertAdjacentHTML('beforeend', '<img data-viewer-thumbnail="thumbnail">');
            tag.registerThumbnails();

            expect(load).toHaveBeenCalledTimes(3);
        });

        test('should do nothing without a thumbnail loader', () => {
            const tag = createTag();
            tag.root = document.createElement('div');
            tag.root.innerHTML = '<img data-viewer-thumbnail="thumbnail">';

            expect(() => tag.registerThumbnails()).not.toThrow();
        });
    });
});
