/**
 * Tests for the accessibility logic of the riot tag tags/geoMapSearch.tag: the
 * draw tools are named in the language of the page, and the visible map section
 * can be taken as search area without drawing with a pointer.
 *
 * The tag source is compiled with riot-compiler and its script function is run
 * against a minimal mock tag context (see thumbnails.tag.test.js).
 */

const fs = require('fs');
const path = require('path');
const compiler = require('riot-compiler');

const TAG_PATH = path.resolve(__dirname, '../geoMapSearch.tag');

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

afterEach(() => {
    delete global.L;
    delete global.viewerJS;
});

/** Creates a tag context without mounting it and runs the tag script on it. */
function createTag() {
    const ctx = { opts: {}, refs: {}, on: () => {} };
    scriptFn.call(ctx, ctx.opts);
    return ctx;
}

/** Stubs the parts of Leaflet a control needs and returns the control that gets created. */
function stubLeafletControl() {
    const control = { addTo: jest.fn() };
    global.L = {
        control: jest.fn(() => control),
        DomUtil: {
            create: (tagName, className, parent) => {
                const element = document.createElement(tagName);
                element.className = className;
                if (parent) {
                    parent.appendChild(element);
                }
                return element;
            },
        },
        DomEvent: {
            disableClickPropagation: jest.fn(),
            on: (element, type, handler) => element.addEventListener(type, handler),
            preventDefault: (event) => event.preventDefault(),
        },
    };
    return control;
}

describe('geoMapSearch.tag', () => {
    describe('searchInMapView', () => {
        test('replaces the search area with a rectangle just inside the visible map section', () => {
            const padded = { padded: true };
            const bounds = { pad: jest.fn(() => padded) };
            const rectangles = [];
            class Rectangle {
                constructor(latLngBounds, style) {
                    this.bounds = latLngBounds;
                    this.style = style;
                    rectangles.push(this);
                }
            }
            global.L = { Rectangle };
            const tag = createTag();
            const calls = [];
            tag.geoMap = { map: { getBounds: () => bounds } };
            tag.drawLayer = { config: { style: { color: 'red' } } };
            tag.onLayerDeleted = jest.fn(() => calls.push('deleted'));
            tag.onLayerDrawn = jest.fn(() => calls.push('drawn'));

            tag.searchInMapView();

            expect(bounds.pad).toHaveBeenCalledWith(-0.05);
            expect(calls).toEqual(['deleted', 'drawn']);
            expect(tag.onLayerDrawn).toHaveBeenCalledWith({ layer: rectangles[0] });
            expect(rectangles[0].bounds).toBe(padded);
            expect(rectangles[0].style).toEqual({ color: 'red' });
        });
    });

    describe('initViewAreaControl', () => {
        test('adds a button to the map that sets the search area on click', () => {
            const control = stubLeafletControl();
            const tag = createTag();
            const map = {};
            tag.searchInMapView = jest.fn();

            tag.initViewAreaControl({ map });
            const bar = control.onAdd();
            const click = new MouseEvent('click', { cancelable: true });
            tag.viewAreaButton.dispatchEvent(click);

            expect(global.L.control).toHaveBeenCalledWith({ position: 'topleft' });
            expect(control.addTo).toHaveBeenCalledWith(map);
            expect(bar.contains(tag.viewAreaButton)).toBe(true);
            expect(tag.viewAreaButton.getAttribute('role')).toBe('button');
            expect(tag.viewAreaButton.hasAttribute('href')).toBe(true);
            expect(global.L.DomEvent.disableClickPropagation).toHaveBeenCalledWith(bar);
            expect(tag.searchInMapView).toHaveBeenCalledTimes(1);
            expect(click.defaultPrevented).toBe(true);
        });
    });

    describe('onLayerDeleted', () => {
        test('takes the search area off the map even if it was not drawn with the tools', () => {
            const tag = createTag();
            const area = { remove: jest.fn() };
            tag.searchLayer = area;
            tag.drawnItems = { removeLayer: jest.fn() };
            tag.notifyFeatureSet = jest.fn();

            tag.onLayerDeleted();

            expect(tag.drawnItems.removeLayer).toHaveBeenCalledWith(area);
            expect(area.remove).toHaveBeenCalled();
            expect(tag.searchLayer).toBeUndefined();
            expect(tag.notifyFeatureSet).toHaveBeenCalledWith(undefined);
        });
    });

    describe('translateDrawTools', () => {
        test('names the draw tools, their hints and the view area button in the language of the page', async () => {
            const drawLocal = {
                toolbar: { actions: {}, finish: {}, undo: {} },
                handlers: { circle: { tooltip: {} }, rectangle: { tooltip: {} }, simpleshape: { tooltip: {} }, polygon: { tooltip: {} } },
            };
            global.L = { drawLocal: { draw: drawLocal } };
            const requested = [];
            global.viewerJS = {
                translator: {
                    addTranslations: (keys) => {
                        requested.push(...keys);
                        return Promise.resolve();
                    },
                    translate: (key) => `[${key}]`,
                },
            };
            const container = document.createElement('div');
            container.innerHTML = '<a class="leaflet-draw-draw-polygon" title="Draw a polygon"><span class="sr-only">Draw a polygon</span></a>';
            const tag = createTag();
            tag.viewAreaButton = document.createElement('a');
            const rectangleTool = { _initialLabelText: 'Click and drag to draw rectangle.', _endLabelText: 'Release mouse to finish drawing.' };
            tag.drawControl = { _toolbars: { draw: { _modes: { rectangle: { handler: rectangleTool } } } } };

            tag.translateDrawTools(container);
            await Promise.resolve();

            const polygon = container.querySelector('.leaflet-draw-draw-polygon');
            expect(polygon.getAttribute('title')).toBe('[maps__draw_polygon]');
            expect(polygon.querySelector('.sr-only').textContent).toBe('[maps__draw_polygon]');
            expect(tag.viewAreaButton.getAttribute('aria-label')).toBe('[maps__search_in_view]');
            expect(tag.viewAreaButton.getAttribute('title')).toBe('[maps__search_in_view]');
            expect(drawLocal.toolbar.finish.text).toBe('[maps__draw_finish]');
            expect(drawLocal.handlers.polygon.tooltip.start).toBe('[maps__draw_hint_polygon_start]');
            expect(drawLocal.handlers.polygon.tooltip.end).toBe('[maps__draw_hint_polygon_end]');
            expect(rectangleTool).toEqual({ _initialLabelText: '[maps__draw_hint_start]', _endLabelText: '[maps__draw_hint_release]' });
            expect(requested).toEqual(expect.arrayContaining(['maps__draw_circle', 'maps__search_in_view', 'cancel']));
        });
    });
});
