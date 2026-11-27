/**
 * Tests for the title overlay logic of the riot tag tags/timematrix.tag: a title the tile cuts off is available in
 * full as tooltip, and Escape hides the overlay of the tile in use.
 *
 * The tag source is compiled with riot-compiler and its script function is run
 * against a minimal mock tag context (see thumbnails.tag.test.js).
 */

const fs = require('fs');
const path = require('path');
const compiler = require('riot-compiler');

const TAG_PATH = path.resolve(__dirname, '../timematrix.tag');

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

/** Creates a tag context on a root with two tiles, without mounting it, and collects the lifecycle handlers it registers. */
function createTag() {
    document.body.innerHTML = `
        <div id="root">
            <div class="timematrix__img"><a href="#one"><div class="timematrix__text"><p class="timetext">First title</p></div></a></div>
            <div class="timematrix__img"><a href="#two"><div class="timematrix__text"><p class="timetext">Second title</p></div></a></div>
        </div>`;
    const lifecycle = [];
    const ctx = { opts: {}, refs: {}, root: document.getElementById('root'), on: (name, handler) => lifecycle.push([name, handler]) };
    scriptFn.call(ctx, ctx.opts);
    return { tag: ctx, lifecycle, tiles: [...document.querySelectorAll('.timematrix__img')] };
}

const press = (key) => document.dispatchEvent(new KeyboardEvent('keydown', { key }));

describe('timematrix.tag', () => {
    describe('showFullTitle', () => {
        function hover(tag, link, heights) {
            const text = link.querySelector('.timetext');
            Object.defineProperty(text, 'scrollHeight', { value: heights.scroll, configurable: true });
            Object.defineProperty(text, 'clientHeight', { value: heights.client, configurable: true });
            const event = { currentTarget: link };
            tag.showFullTitle(event);
            return event;
        }

        test('gives the link the full title while the tile cuts it off', () => {
            const { tag, tiles } = createTag();
            const link = tiles[0].querySelector('a');
            const event = hover(tag, link, { scroll: 470, client: 125 });
            expect(link.getAttribute('title')).toBe('First title');
            expect(event.preventUpdate).toBe(true);
        });

        test('leaves a title that fits without tooltip and takes an outdated one away', () => {
            const { tag, tiles } = createTag();
            const link = tiles[0].querySelector('a');
            link.setAttribute('title', 'outdated');
            hover(tag, link, { scroll: 65, client: 65 });
            expect(link.hasAttribute('title')).toBe(false);
        });
    });

    describe('dismissTitles', () => {
        let tag;
        let tiles;
        let lifecycle;

        beforeEach(() => {
            ({ tag, tiles, lifecycle } = createTag());
            tag.bindDismissKey();
        });

        afterEach(() => {
            tag.unbindDismissKey();
        });

        const dismissed = (tile) => tile.classList.contains('-dismissed');

        test('Escape hides the title of the tile that holds the focus, and only that one', () => {
            tiles[0].querySelector('a').focus();
            press('Escape');
            expect(tiles.map(dismissed)).toEqual([true, false]);
        });

        test('Escape hides the title of the tile under the pointer', () => {
            tag.root.querySelector = (selector) => (selector.includes(':hover') ? tiles[1] : null);
            press('Escape');
            expect(tiles.map(dismissed)).toEqual([false, true]);
        });

        test('other keys leave the titles alone', () => {
            tiles[0].querySelector('a').focus();
            press('Enter');
            expect(tiles.map(dismissed)).toEqual([false, false]);
        });

        test('the title returns once the focus leaves the tile', () => {
            tiles[0].querySelector('a').focus();
            press('Escape');
            tiles[1].querySelector('a').focus();
            expect(dismissed(tiles[0])).toBe(false);
        });

        test('the title stays away while the focus is still on the tile the pointer leaves', () => {
            tiles[0].querySelector('a').focus();
            press('Escape');
            tiles[0].dispatchEvent(new MouseEvent('mouseleave'));
            expect(dismissed(tiles[0])).toBe(true);
        });

        test('the title returns once the pointer leaves a tile without focus', () => {
            tag.root.querySelector = (selector) => (selector.includes(':hover') ? tiles[1] : null);
            press('Escape');
            tiles[1].dispatchEvent(new MouseEvent('mouseleave'));
            expect(dismissed(tiles[1])).toBe(false);
        });

        test('listens on the page only while the tag is mounted', () => {
            expect(lifecycle).toContainEqual(['mount', tag.bindDismissKey]);
            expect(lifecycle).toContainEqual(['unmount', tag.unbindDismissKey]);
            tag.unbindDismissKey();
            tiles[0].querySelector('a').focus();
            press('Escape');
            expect(dismissed(tiles[0])).toBe(false);
        });
    });
});
