/**
 * Unit tests for the image modes of viewerJS.archives: which mode the images of a linked record are shown in,
 * and how the single image and the galleries are shown.
 *
 * jQuery is wired up by jest-setup-browser.js. Each viewerJS module keeps its own viewerJS object under
 * Node, so the iiif helpers are attached to the archives object by hand.
 */
const iiifModule = require('../viewerJS.iiif.js');
const viewerJS = require('../viewerJS.archives.js');

iiifModule.isString = (v) => typeof v === 'string';
viewerJS.iiif = iiifModule.iiif;

const archives = viewerJS.archives;

const imageService = (id) => ({ id: `https://example.com/iiif/image/${id}`, type: 'ImageService3' });

/** Creates a canvas whose thumbnail carries the auth probe service the viewer adds to every page that is not open access. */
function canvas(id) {
    const service = imageService(id);
    service.service = [{ id: `https://example.com/probe/${id}`, type: 'AuthProbeService2' }];
    return { id, type: 'Canvas', thumbnail: [{ id: `${id}-thumb`, service: [service] }] };
}

/** Creates a range starting at the given canvas. */
function range(canvasId) {
    return { type: 'Range', items: [{ id: canvasId, type: 'Canvas' }] };
}

describe('viewerJS.archives.resolveImageMode', () => {
    const pages = [canvas('c1'), canvas('c2'), canvas('c3')];

    test('should always show the single image when configured', () => {
        expect(archives.resolveImageMode({ items: pages, structures: [range('c1'), range('c2')] }, 'SINGLE_IMAGE')).toBe('SINGLE_IMAGE');
    });

    test('should show all pages when configured and the record has several pages', () => {
        expect(archives.resolveImageMode({ items: pages }, 'PAGE_GALLERY')).toBe('PAGE_GALLERY');
    });

    test('should fall back to the single image for a record with one or no page', () => {
        expect(archives.resolveImageMode({ items: [canvas('c1')] }, 'PAGE_GALLERY')).toBe('SINGLE_IMAGE');
        expect(archives.resolveImageMode({}, 'PAGE_GALLERY')).toBe('SINGLE_IMAGE');
    });

    test('should show the structure gallery for several structure elements', () => {
        expect(archives.resolveImageMode({ items: pages, structures: [range('c1'), range('c3')] }, 'STRUCTURE_GALLERY')).toBe('STRUCTURE_GALLERY');
    });

    test('should show the structure gallery when no mode is given', () => {
        expect(archives.resolveImageMode({ items: pages, structures: [range('c1'), range('c3')] }, undefined)).toBe('STRUCTURE_GALLERY');
    });

    test('should fall back to the single image for one or no structure element', () => {
        expect(archives.resolveImageMode({ items: pages, structures: [range('c1')] }, 'STRUCTURE_GALLERY')).toBe('SINGLE_IMAGE');
        expect(archives.resolveImageMode({ items: pages }, 'STRUCTURE_GALLERY')).toBe('SINGLE_IMAGE');
    });

    test('should show the single image instead of all pages where the visitor may not see the images', () => {
        expect(archives.resolveImageMode({ items: pages }, 'PAGE_GALLERY', false)).toBe('SINGLE_IMAGE');
    });

    test('should keep the structure gallery where the visitor may not see the images, as before', () => {
        expect(archives.resolveImageMode({ items: pages, structures: [range('c1'), range('c3')] }, 'STRUCTURE_GALLERY', false)).toBe('STRUCTURE_GALLERY');
    });

    test('should not show the volumes of a multi-volume work as pages', () => {
        const collection = {
            type: 'Collection',
            items: [
                { id: 'v1', type: 'Manifest' },
                { id: 'v2', type: 'Manifest' },
            ],
        };
        expect(archives.resolveImageMode(collection, 'PAGE_GALLERY')).toBe('SINGLE_IMAGE');
    });
});

describe('viewerJS.archives.showSingleImage', () => {
    const thumbnail = { id: 'https://example.com/iiif/image/1/full/!400,400/0/default.jpg', service: [imageService('1')] };
    const manifest = (thumb) => ({ label: { none: ['Letter'] }, thumbnail: thumb ? [thumb] : [] });
    const $img = () => $('.archives__object-image img');

    beforeEach(() => {
        global.currentLang = 'de';
        document.body.innerHTML = '<div class="archives__object-metadata"></div><div class="archives__object-image"><a><img></a></div>';
    });

    test('should show the thumbnail beside the metadata, as before', () => {
        archives.showSingleImage(manifest(thumbnail));

        expect($img().attr('src')).toBe(thumbnail.id);
        expect($img().attr('srcset')).toBeUndefined();
        expect($img().attr('alt')).toBe('Letter');

        $img().trigger('load');
        expect($('.archives__object-metadata').hasClass('-singleImage')).toBe(true);
    });

    test('should hide the image if the record has no thumbnail', () => {
        archives.showSingleImage(manifest(undefined));

        expect($('.archives__object-image').css('display')).toBe('none');
    });

    test('should hide the image if it cannot be loaded, as before', () => {
        archives.showSingleImage(manifest(thumbnail));

        $img().trigger('error');

        expect($('.archives__object-image').css('display')).toBe('none');
    });
});

describe('viewerJS.archives.showGallery', () => {
    const $recordPiInput = () => $('<input data-label-images="Images of the record" data-label-page="Page">');

    beforeEach(() => {
        global.currentLang = 'de';
        global.riot = { mount: jest.fn() };
        document.body.innerHTML = '<div class="archives__object-thumbnails"></div>';
    });

    afterEach(() => {
        delete global.riot;
    });

    test('should render all pages in batches as a named list', () => {
        archives.showGallery({ items: [] }, 'PAGE_GALLERY', $recordPiInput());

        const $gallery = $('.archives__object-thumbnails');
        expect($gallery.hasClass('-pages')).toBe(true);
        expect($gallery.attr('aria-label')).toBe('Images of the record');
        expect(riot.mount).toHaveBeenCalledWith(
            '.archives__object-thumbnails',
            'thumbnails',
            expect.objectContaining({ type: 'items', batchsize: 24, index: -1, list: true, msg: { page: 'Page' } })
        );
    });

    test('should render the structure elements by shelfmark without marking one as the current page', () => {
        archives.showGallery({ structures: [] }, 'STRUCTURE_GALLERY', $recordPiInput());

        const opts = riot.mount.mock.calls[0][2];
        expect($('.archives__object-thumbnails').hasClass('-pages')).toBe(false);
        expect(opts).toMatchObject({ type: 'structures', label: 'MD_SHELFMARK', index: -1, list: true });
        expect(opts.batchsize).toBeUndefined();
        expect(opts.msg).toBeUndefined();
    });

    test('should link a thumbnail to the full screen view of its page', () => {
        archives.showGallery({ items: [] }, 'PAGE_GALLERY', $recordPiInput());

        const { link } = riot.mount.mock.calls[0][2];
        expect(link({ homepage: [{ id: 'https://example.com/viewer/image/PI/3/' }] })).toBe('https://example.com/viewer/fullscreen/PI/3/');
        expect(link({})).toBeUndefined();
    });
});

describe('viewerJS.archives.refreshStickyWithChromeHack', () => {
    let refresh;
    let scroll;

    beforeEach(() => {
        refresh = jest.spyOn(archives, 'refreshHcSticky').mockImplementation(() => {});
        scroll = jest.spyOn($.fn, 'scrollTop');
    });

    afterEach(() => {
        refresh.mockRestore();
        scroll.mockRestore();
        delete window.matchMedia;
    });

    test('should not jump to the top where the columns are stacked, so a touch scroll is not stopped', () => {
        window.matchMedia = () => ({ matches: true });

        archives.refreshStickyWithChromeHack();

        expect(refresh).toHaveBeenCalled();
        expect(scroll).not.toHaveBeenCalled();
    });

    test('should keep the jump to the top beside the sticky columns', () => {
        window.matchMedia = () => ({ matches: false });

        archives.refreshStickyWithChromeHack();

        expect(refresh).toHaveBeenCalled();
        expect(scroll).toHaveBeenCalledWith(0);
    });
});
