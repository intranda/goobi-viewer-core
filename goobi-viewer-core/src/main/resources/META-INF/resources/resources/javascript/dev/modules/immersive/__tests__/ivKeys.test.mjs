/**
 * Unit tests for the immersive key dispatcher: one document-level keydown
 * listener, handlers consulted in priority order, first consumer wins.
 */
import { jest } from '@jest/globals';
import { createKeyDispatcher, registerViewerNavKeys, readCharKeysEnabled, writeCharKeysEnabled, pageStorage } from '../ivKeys.mjs';

describe('createKeyDispatcher', () => {
    test('consults handlers in priority order and stops at the first consumer', () => {
        const keys = createKeyDispatcher();
        const calls = [];
        keys.register(20, (e) => {
            calls.push('grid');
            return e.key === 'g';
        });
        keys.register(10, (e) => {
            calls.push('modal');
            return e.key === 'm';
        });

        expect(keys.handleEvent({ key: 'm' })).toBe(true);
        expect(calls).toEqual(['modal']);

        calls.length = 0;
        expect(keys.handleEvent({ key: 'g' })).toBe(true);
        expect(calls).toEqual(['modal', 'grid']);

        calls.length = 0;
        expect(keys.handleEvent({ key: 'x' })).toBe(false);
        expect(calls).toEqual(['modal', 'grid']);
    });

    test('handlers registered late still slot in by priority (async setups)', () => {
        const keys = createKeyDispatcher();
        const calls = [];
        keys.register(40, () => {
            calls.push('panels');
            return true;
        });
        keys.register(30, () => {
            calls.push('dropdown');
            return true;
        });
        keys.handleEvent({ key: 'Escape' });
        expect(calls).toEqual(['dropdown']);
    });

    test('attach binds a single document keydown listener that runs the dispatch', () => {
        const keys = createKeyDispatcher();
        const seen = jest.fn(() => true);
        keys.register(10, seen);
        keys.attach(document);
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'a' }));
        expect(seen).toHaveBeenCalledTimes(1);
    });
});

describe('registerViewerNavKeys', () => {
    let keys;
    let viewer;
    let stageEl;

    const dispatch = (key, extra = {}) => keys.handleEvent({ key, target: document.body, ...extra });

    beforeEach(() => {
        document.body.innerHTML = `
            <div class="immersive">
                <div data-immersive-image tabindex="-1"><div class="osd-canvas" tabindex="0"></div></div>
            </div>`;
        stageEl = document.querySelector('[data-immersive-image]');
        keys = createKeyDispatcher();
        viewer = {
            allowZoom: true,
            prev: jest.fn(),
            next: jest.fn(),
            resetView: jest.fn(),
            zoomIn: jest.fn(),
            zoomOut: jest.fn(),
            rotateLeft: jest.fn(),
            rotateRight: jest.fn(),
        };
        registerViewerNavKeys(keys, viewer, stageEl);
    });

    test('pages with the arrow keys when nothing owns them', () => {
        expect(dispatch('ArrowRight')).toBe(true);
        expect(viewer.next).toHaveBeenCalledTimes(1);
        expect(dispatch('ArrowLeft')).toBe(true);
        expect(viewer.prev).toHaveBeenCalledTimes(1);
    });

    test('resets on 0 and zooms on the +/- keys of either layout', () => {
        expect(dispatch('0')).toBe(true);
        expect(viewer.resetView).toHaveBeenCalledTimes(1);
        // German '+' and US 'Shift+=' both arrive as '+' / '='; both zoom in
        expect(dispatch('+')).toBe(true);
        expect(dispatch('=')).toBe(true);
        expect(viewer.zoomIn).toHaveBeenCalledTimes(2);
        expect(dispatch('-')).toBe(true);
        expect(dispatch('_')).toBe(true);
        expect(viewer.zoomOut).toHaveBeenCalledTimes(2);
    });

    test('zooms on Shift+Up/Down but leaves plain Up/Down to OSD panning', () => {
        expect(dispatch('ArrowUp', { shiftKey: true })).toBe(true);
        expect(viewer.zoomIn).toHaveBeenCalledTimes(1);
        expect(dispatch('ArrowDown', { shiftKey: true })).toBe(true);
        expect(viewer.zoomOut).toHaveBeenCalledTimes(1);
        expect(dispatch('ArrowUp')).toBe(false);
        expect(dispatch('ArrowDown')).toBe(false);
    });

    test('rotates on r / Shift+R and stays available without zoom rights', () => {
        expect(dispatch('r')).toBe(true);
        expect(viewer.rotateRight).toHaveBeenCalledTimes(1);
        expect(dispatch('R', { shiftKey: true })).toBe(true);
        expect(viewer.rotateLeft).toHaveBeenCalledTimes(1);
        viewer.allowZoom = false;
        expect(dispatch('r')).toBe(true);
        expect(viewer.rotateRight).toHaveBeenCalledTimes(2);
    });

    test('ignores the zoom keys when the record forbids zooming', () => {
        viewer.allowZoom = false;
        expect(dispatch('+')).toBe(false);
        expect(dispatch('-')).toBe(false);
        expect(dispatch('ArrowUp', { shiftKey: true })).toBe(false);
        expect(viewer.zoomIn).not.toHaveBeenCalled();
        expect(viewer.zoomOut).not.toHaveBeenCalled();
        // paging stays available without zoom rights
        expect(dispatch('ArrowRight')).toBe(true);
        expect(viewer.next).toHaveBeenCalledTimes(1);
    });

    test('leaves the keys alone while the user is typing', () => {
        const input = document.createElement('input');
        document.body.appendChild(input);
        expect(keys.handleEvent({ key: 'ArrowRight', target: input })).toBe(false);
        expect(viewer.next).not.toHaveBeenCalled();
    });

    test('defers to OSD when the stage itself has focus (no double navigation)', () => {
        stageEl.querySelector('.osd-canvas').focus();
        expect(stageEl.contains(document.activeElement)).toBe(true);
        expect(dispatch('ArrowRight')).toBe(false);
        expect(viewer.next).not.toHaveBeenCalled();
    });

    test('bails while an overlay, panel or popover is open', () => {
        for (const html of [
            '<div id="immersivePageDropdown"></div>',
            '<div id="immersiveGridOverlay"></div>',
            '<div class="immersive__panel-left is-open"></div>',
            '<div class="popover show"></div>',
        ]) {
            document.body.insertAdjacentHTML('beforeend', html);
            expect(dispatch('ArrowRight')).toBe(false);
            document.body.lastElementChild.remove();
        }
        expect(viewer.next).not.toHaveBeenCalled();
    });

    test('bails on modifier combinations so browser zoom and Alt+digit survive', () => {
        expect(dispatch('+', { ctrlKey: true })).toBe(false);
        expect(dispatch('-', { metaKey: true })).toBe(false);
        expect(dispatch('ArrowRight', { altKey: true })).toBe(false);
        expect(viewer.zoomIn).not.toHaveBeenCalled();
        expect(viewer.next).not.toHaveBeenCalled();
    });

    test('ignores keys it does not own', () => {
        expect(dispatch('a')).toBe(false);
        expect(dispatch('ArrowUp')).toBe(false);
        expect(dispatch('ArrowDown')).toBe(false);
    });
});

describe('single-character shortcuts switch', () => {
    const memoryStorage = () => {
        const data = {};
        return { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => (data[k] = v) };
    };
    const viewerStub = () => ({ allowZoom: true, prev: jest.fn(), next: jest.fn(), resetView: jest.fn(), zoomIn: jest.fn(), zoomOut: jest.fn(), rotateLeft: jest.fn(), rotateRight: jest.fn() });

    test('is on by default, also when the storage cannot be read', () => {
        expect(readCharKeysEnabled(memoryStorage())).toBe(true);
        expect(
            readCharKeysEnabled({
                getItem: () => {
                    throw new Error('blocked');
                },
            })
        ).toBe(true);
    });

    test('remembers that the visitor turned the keys off and on again', () => {
        const storage = memoryStorage();
        writeCharKeysEnabled(storage, false);
        expect(readCharKeysEnabled(storage)).toBe(false);
        writeCharKeysEnabled(storage, true);
        expect(readCharKeysEnabled(storage)).toBe(true);
    });

    test('keeps the choice for the page when the storage refuses it, until a write succeeds again', () => {
        const blocked = {
            getItem: () => null,
            setItem: () => {
                throw new Error('blocked');
            },
        };
        writeCharKeysEnabled(blocked, false);
        expect(readCharKeysEnabled(blocked)).toBe(false);

        const working = memoryStorage();
        writeCharKeysEnabled(working, true);
        expect(readCharKeysEnabled(blocked)).toBe(true);
    });

    test('the storage of the page is null where the browser denies access to it', () => {
        expect(pageStorage()).toBe(globalThis.localStorage);
        const original = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
        Object.defineProperty(globalThis, 'localStorage', {
            configurable: true,
            get: () => {
                throw new Error('SecurityError');
            },
        });
        try {
            expect(pageStorage()).toBeNull();
            expect(readCharKeysEnabled(pageStorage())).toBe(true);
        } finally {
            Object.defineProperty(globalThis, 'localStorage', original);
        }
    });

    test('the navigation keys read the switch of the page without being told to', () => {
        document.body.innerHTML = '<div data-immersive-image tabindex="-1"></div>';
        const keys = createKeyDispatcher();
        const viewer = viewerStub();
        registerViewerNavKeys(keys, viewer, document.querySelector('[data-immersive-image]'));
        const press = (key) => keys.handleEvent({ key, target: document.body });

        writeCharKeysEnabled(globalThis.localStorage, false);
        expect(press('r')).toBe(false);
        expect(viewer.rotateRight).not.toHaveBeenCalled();

        writeCharKeysEnabled(globalThis.localStorage, true);
        expect(press('r')).toBe(true);
        expect(viewer.rotateRight).toHaveBeenCalled();
        globalThis.localStorage.clear();
    });

    test('a key event without a key, as autofill sends it, is left alone', () => {
        document.body.innerHTML = '<div data-immersive-image tabindex="-1"></div>';
        const keys = createKeyDispatcher();
        registerViewerNavKeys(keys, viewerStub(), document.querySelector('[data-immersive-image]'), 50, () => false);
        expect(() => keys.handleEvent({ target: document.body })).not.toThrow();
    });

    test('turned off: character keys are left alone, arrow keys keep working', () => {
        document.body.innerHTML = '<div data-immersive-image tabindex="-1"></div>';
        const keys = createKeyDispatcher();
        const viewer = viewerStub();
        registerViewerNavKeys(keys, viewer, document.querySelector('[data-immersive-image]'), 50, () => false);
        const press = (key, extra = {}) => keys.handleEvent({ key, target: document.body, ...extra });

        ['0', 'r', 'R', '+', '-'].forEach((key) => expect(press(key)).toBe(false));
        expect(viewer.resetView).not.toHaveBeenCalled();
        expect(viewer.rotateRight).not.toHaveBeenCalled();
        expect(viewer.zoomIn).not.toHaveBeenCalled();

        expect(press('ArrowRight')).toBe(true);
        expect(viewer.next).toHaveBeenCalled();
        expect(press('ArrowUp', { shiftKey: true })).toBe(true);
        expect(viewer.zoomIn).toHaveBeenCalled();
    });
});
