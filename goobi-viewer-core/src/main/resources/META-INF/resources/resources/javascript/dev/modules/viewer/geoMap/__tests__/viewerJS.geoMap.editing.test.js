/**
 * Keyboard editing of drawn shapes, run against the real Leaflet and Leaflet.draw.
 */
global.L = require('leaflet');
require('leaflet-draw');

const viewerJS = require('./geomap-loader')([]);

// Leaflet.draw still calls the deprecated L.LineUtil._flat, which warns on every editing.enable(); other warnings stay visible
const originalWarn = console.warn;
beforeAll(() => {
    jest.spyOn(console, 'warn').mockImplementation((...args) => {
        if (!String(args[0]).startsWith('Deprecated use of _flat')) {
            originalWarn(...args);
        }
    });
});
afterAll(() => {
    console.warn.mockRestore();
});

describe('keyboard editing of drawn shapes', () => {
    let map;
    let geoMap;
    let editEvents;

    beforeEach(() => {
        document.body.innerHTML = '<div id="map"></div>';
        map = L.map('map', { center: [50, 10], zoom: 6, renderer: new L.SVG() });
        viewerJS.translator = { addTranslations: () => Promise.resolve(), translate: (key) => `[${key}]` };
        geoMap = Object.create(viewerJS.GeoMap.prototype);
        geoMap.map = map;
        geoMap.enableKeyboardEditing();
        editEvents = [];
        [L.Draw.Event.EDITMOVE, L.Draw.Event.EDITRESIZE, L.Draw.Event.EDITVERTEX].forEach((type) => map.on(type, () => editEvents.push(type)));
    });

    afterEach(() => {
        map.remove();
        delete viewerJS.translator;
    });

    function press(element, key, init = {}) {
        const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
        element.dispatchEvent(event);
        return event;
    }

    const pixel = (latlng) => map.latLngToContainerPoint(latlng);

    function editableRectangle() {
        const rectangle = L.rectangle([
            [49, 9],
            [51, 11],
        ]).addTo(map);
        rectangle.editing.enable();
        return rectangle;
    }

    test('an arrow key on a corner resizes the rectangle and reports the edit', () => {
        const rectangle = editableRectangle();
        const northEast = rectangle.editing._resizeMarkers[1];
        const before = pixel(rectangle.getBounds().getNorthEast());
        const event = press(northEast.getElement(), 'ArrowRight');
        const after = pixel(rectangle.getBounds().getNorthEast());
        expect(event.defaultPrevented).toBe(true);
        expect(after.x - before.x).toBeCloseTo(10, 0);
        expect(after.y).toBeCloseTo(before.y, 0);
        expect(editEvents).toEqual([L.Draw.Event.EDITRESIZE]);
    });

    test('the centre handle moves the whole rectangle, with Shift in larger steps', () => {
        const rectangle = editableRectangle();
        const center = rectangle.editing._moveMarker.getElement();
        const start = pixel(rectangle.getBounds().getCenter());
        press(center, 'ArrowUp');
        const small = pixel(rectangle.getBounds().getCenter());
        press(center, 'ArrowUp', { shiftKey: true });
        const large = pixel(rectangle.getBounds().getCenter());
        expect(small.y - start.y).toBeCloseTo(-10, 0);
        expect(large.y - small.y).toBeCloseTo(-50, 0);
        expect(editEvents).toEqual([L.Draw.Event.EDITMOVE, L.Draw.Event.EDITMOVE]);
    });

    test('a polygon point moves with the arrow keys', () => {
        const polygon = L.polygon([
            [49, 9],
            [51, 9],
            [50, 11],
        ]).addTo(map);
        polygon.editing.enable();
        const vertex = polygon.editing._verticesHandlers[0]._markers[0];
        const before = pixel(polygon.getLatLngs()[0][0]);
        press(vertex.getElement(), 'ArrowDown');
        const after = pixel(polygon.getLatLngs()[0][0]);
        expect(after.y - before.y).toBeCloseTo(10, 0);
        expect(editEvents).toEqual([L.Draw.Event.EDITVERTEX]);
    });

    test('the edge handle of a circle changes the radius', () => {
        const circle = L.circle([50, 10], { radius: 50000 }).addTo(map);
        circle.editing.enable();
        const radius = circle.getRadius();
        press(circle.editing._resizeMarkers[0].getElement(), 'ArrowRight', { shiftKey: true });
        expect(circle.getRadius()).toBeGreaterThan(radius);
        expect(editEvents).toEqual([L.Draw.Event.EDITRESIZE]);
    });

    test('the handles are named after what they change and carry the key hint', () => {
        const rectangle = editableRectangle();
        const polygon = L.polygon([
            [52, 12],
            [53, 12],
            [52.5, 13],
        ]).addTo(map);
        polygon.editing.enable();
        const circle = L.circle([48, 8], { radius: 30000 }).addTo(map);
        circle.editing.enable();
        const name = (marker) => marker.getElement().getAttribute('aria-label');
        const handler = polygon.editing._verticesHandlers[0];
        expect(name(rectangle.editing._moveMarker)).toBe('[maps__edit_move]');
        expect(name(rectangle.editing._resizeMarkers[0])).toBe('[maps__edit_corner]');
        expect(name(circle.editing._resizeMarkers[0])).toBe('[maps__edit_radius]');
        expect(name(handler._markers[0])).toBe('[maps__edit_vertex]');
        expect(name(handler._markers[0]._middleRight)).toBe('[maps__edit_new_vertex]');
        expect(rectangle.editing._moveMarker.getElement().getAttribute('title')).toBe('[maps__edit_hint]');
        expect(handler._markers[0].getElement().getAttribute('title')).toBe('[maps__edit_hint_vertex]');
    });

    function editablePolygon(points) {
        const polygon = L.polygon(points).addTo(map);
        polygon.editing.enable();
        return polygon;
    }

    const square = [
        [49, 9],
        [51, 9],
        [51, 11],
        [49, 11],
    ];

    test('Delete removes a polygon point and hands the focus to its neighbour', () => {
        const polygon = editablePolygon(square);
        const markers = polygon.editing._verticesHandlers[0]._markers;
        const [first, second] = markers;
        second.getElement().focus();
        const event = press(second.getElement(), 'Delete');
        expect(event.defaultPrevented).toBe(true);
        expect(polygon.getLatLngs()[0]).toHaveLength(3);
        expect(document.activeElement).toBe(first.getElement());
        expect(editEvents).toEqual([L.Draw.Event.EDITVERTEX]);
    });

    test('Delete keeps the points of a triangle and the focus', () => {
        const polygon = editablePolygon(square.slice(0, 3));
        const vertex = polygon.editing._verticesHandlers[0]._markers[1].getElement();
        vertex.focus();
        press(vertex, 'Backspace');
        expect(polygon.getLatLngs()[0]).toHaveLength(3);
        expect(document.activeElement).toBe(vertex);
    });

    test('Enter and Space on a polygon point are swallowed, so the button helper cannot remove it', () => {
        const polygon = editablePolygon(square);
        const vertex = polygon.editing._verticesHandlers[0]._markers[0].getElement();
        expect(press(vertex, 'Enter').defaultPrevented).toBe(true);
        expect(press(vertex, ' ').defaultPrevented).toBe(true);
        expect(polygon.getLatLngs()[0]).toHaveLength(4);
    });

    test('a new point inserted by a click is named as a point', () => {
        const polygon = editablePolygon(square.slice(0, 3));
        const middle = polygon.editing._verticesHandlers[0]._markers[0]._middleRight;
        expect(press(middle.getElement(), 'Enter').defaultPrevented).toBe(false);
        middle.fire('click');
        expect(polygon.getLatLngs()[0]).toHaveLength(4);
        expect(middle.getElement().getAttribute('aria-label')).toBe('[maps__edit_vertex]');
    });

    test('the points set while a polygon is drawn are no edit handles', () => {
        const icon = new L.DivIcon({ className: 'leaflet-div-icon leaflet-editing-icon' });
        const point = L.marker([50, 10], { icon }).addTo(map);
        const before = pixel(point.getLatLng());
        expect(press(point.getElement(), 'ArrowRight').defaultPrevented).toBe(false);
        expect(pixel(point.getLatLng())).toEqual(before);
        expect(point.getElement().hasAttribute('title')).toBe(false);
        geoMap.nameUnnamedMarker(point);
        expect(point.getElement().getAttribute('aria-label')).toBe('Marker');
    });

    test('a new point between two points becomes a point once moved', () => {
        const polygon = L.polygon([
            [49, 9],
            [51, 9],
            [50, 11],
        ]).addTo(map);
        polygon.editing.enable();
        const middle = polygon.editing._verticesHandlers[0]._markers[0]._middleRight;
        press(middle.getElement(), 'ArrowLeft');
        expect(polygon.getLatLngs()[0]).toHaveLength(4);
        expect(middle.getElement().getAttribute('aria-label')).toBe('[maps__edit_vertex]');
    });

    test('other keys, key combinations and ordinary markers are left alone', () => {
        const rectangle = editableRectangle();
        const corner = rectangle.editing._resizeMarkers[1].getElement();
        const marker = L.marker([50, 10]).addTo(map);
        expect(press(corner, 'ArrowRight', { altKey: true }).defaultPrevented).toBe(false);
        expect(press(corner, 'Enter').defaultPrevented).toBe(false);
        expect(press(marker.getElement(), 'ArrowRight').defaultPrevented).toBe(false);
        expect(editEvents).toEqual([]);
    });

    test('edit handles do not get the default marker name', () => {
        const rectangle = editableRectangle();
        const corner = rectangle.editing._resizeMarkers[0];
        corner.getElement().removeAttribute('aria-label');
        geoMap.nameUnnamedMarker(corner);
        expect(corner.getElement().hasAttribute('aria-label')).toBe(false);
        expect(corner.getElement().hasAttribute('data-default-name')).toBe(false);
    });
});
