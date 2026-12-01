/**
 * Unit tests for the tile markup of cmsJS.masonry: a linked tile is one link
 * around title, caption and image, so it is one tab stop with one name.
 */
global.$.fn.masonry = function () {
    return this;
};
global.viewerJS = { getMetadataValue: (value) => value };

const cmsJS = require('../cmsJS.masonry.js');

/** Renders the given media items and returns the grid element. */
function render(mediaItems) {
    document.body.innerHTML = '<div class="grid"></div>';
    cmsJS.masonry.init({ $grid: $('.grid'), loaderSelector: '.none' }, { mediaItems });
    return document.querySelector('.grid');
}

const item = (props) => Object.assign({ label: 'Titel', description: '', link: '', tags: [], image: { '@id': 'http://example.com/a.jpg' } }, props);

describe('cmsJS.masonry', () => {
    test('wraps title, caption and image of a linked tile in one link', () => {
        const grid = render([item({ link: 'http://example.com/page', description: 'Text' })]);
        const links = grid.querySelectorAll('a');
        expect(links).toHaveLength(1);
        expect(links[0].getAttribute('href')).toBe('http://example.com/page');
        expect(links[0].querySelector('.grid-item-title')).not.toBeNull();
        expect(links[0].querySelector('.grid-item-caption h2').textContent).toBe('Titel');
        expect(links[0].querySelector('img').getAttribute('alt')).toBe('');
    });

    test('hides the title from assistive technology where the caption heading repeats it', () => {
        const withCaption = render([item({ link: '/a', description: 'Text' })]).querySelector('.grid-item-title');
        expect(withCaption.getAttribute('aria-hidden')).toBe('true');
        const withoutCaption = render([item({ link: '/a' })]).querySelector('.grid-item-title');
        expect(withoutCaption.hasAttribute('aria-hidden')).toBe(false);
    });

    test('a caption without label has no empty heading and names the link by its text', () => {
        const link = render([item({ link: '/a', label: null, description: 'Text' })]).querySelector('a');
        expect(link.querySelector('h2')).toBeNull();
        expect(link.querySelector('.grid-item-title')).toBeNull();
        expect(link.textContent).toBe('Text');
        expect(link.querySelector('img').getAttribute('alt')).toBe('');
    });

    test('a linked tile without label and description is named by its target', () => {
        const link = render([item({ link: 'http://example.com/page', label: null })]).querySelector('a');
        expect(link.querySelector('img').getAttribute('alt')).toBe('http://example.com/page');
    });

    test('a missing link in any form means no link', () => {
        [undefined, null, ''].forEach((link) => {
            const grid = render([item({ link })]);
            expect(grid.querySelector('a')).toBeNull();
            expect(grid.querySelector('.grid-item > img').getAttribute('alt')).toBe('');
        });
    });

    test('renders a tile without link as plain content', () => {
        const grid = render([item({ description: 'Text' })]);
        expect(grid.querySelector('a')).toBeNull();
        expect(grid.querySelector('.grid-item > img')).not.toBeNull();
        expect(grid.querySelector('.grid-item > .grid-item-caption span').textContent).toBe('Text');
    });

    test('writes labels and descriptions as text, never as markup', () => {
        const grid = render([item({ link: '/a', label: '<b>x</b>', description: '<img src=x onerror=alert(1)>' })]);
        expect(grid.querySelectorAll('img')).toHaveLength(1);
        expect(grid.querySelector('b')).toBeNull();
    });

    test('uses the image service for the tile image and keeps the tag classes', () => {
        const grid = render([item({ important: true, tags: ['a', 'b'], image: { service: { '@id': 'http://example.com/iiif/1' } } })]);
        expect(grid.querySelector('img').getAttribute('src')).toBe('http://example.com/iiif/1/full/max/0/default.jpg');
        expect(grid.querySelector('.grid-item').className).toBe('grid-item important a b');
    });
});
