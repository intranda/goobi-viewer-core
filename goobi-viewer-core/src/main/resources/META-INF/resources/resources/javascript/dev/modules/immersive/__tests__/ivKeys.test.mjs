/**
 * Unit tests for the immersive key dispatcher: one document-level keydown
 * listener, handlers consulted in priority order, first consumer wins.
 */
import { jest } from '@jest/globals';
import { createKeyDispatcher, registerViewerNavKeys, KEY_PRIORITY, readCharKeysEnabled, writeCharKeysEnabled, pageStorage } from '../shared/ivKeys.mjs';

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

    test('Caps Lock does not flip the rotation: plain R rotates right, Shift+R left', () => {
        expect(dispatch('R')).toBe(true);
        expect(viewer.rotateRight).toHaveBeenCalledTimes(1);
        expect(viewer.rotateLeft).not.toHaveBeenCalled();
        expect(dispatch('R', { shiftKey: true })).toBe(true);
        expect(viewer.rotateLeft).toHaveBeenCalledTimes(1);
    });

    test('ignores the zoom keys when the record forbids zooming', () => {
        viewer.allowZoom = false;
        expect(dispatch('+')).toBe(false);
        expect(dispatch('-')).toBe(false);
        expect(dispatch('ArrowUp', { shiftKey: true })).toBe(false);
        expect(viewer.zoomIn).not.toHaveBeenCalled();
        expect(viewer.zoomOut).not.toHaveBeenCalled();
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
    const viewerStub = () => ({
        allowZoom: true,
        prev: jest.fn(),
        next: jest.fn(),
        resetView: jest.fn(),
        zoomIn: jest.fn(),
        zoomOut: jest.fn(),
        rotateLeft: jest.fn(),
        rotateRight: jest.fn(),
    });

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
        registerViewerNavKeys(keys, viewerStub(), document.querySelector('[data-immersive-image]'), KEY_PRIORITY.viewerNav, () => false);
        expect(() => keys.handleEvent({ target: document.body })).not.toThrow();
    });

    test('turned off: character keys are left alone, arrow keys keep working', () => {
        document.body.innerHTML = '<div data-immersive-image tabindex="-1"></div>';
        const keys = createKeyDispatcher();
        const viewer = viewerStub();
        registerViewerNavKeys(keys, viewer, document.querySelector('[data-immersive-image]'), KEY_PRIORITY.viewerNav, () => false);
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

describe('createKeyDispatcher dispatch stability', () => {
    test('a handler that unregisters itself during dispatch does not make the next one skip', () => {
        const keys = createKeyDispatcher();
        const second = jest.fn(() => true);
        const unregister = keys.register(10, () => {
            unregister();
            return false;
        });
        keys.register(20, second);
        expect(keys.handleEvent({ key: 'x' })).toBe(true);
        expect(second).toHaveBeenCalledTimes(1);
    });
});

describe('createKeyDispatcher teardown', () => {
    test('register returns an unregister function', () => {
        const keys = createKeyDispatcher();
        const off = keys.register(10, () => true);
        expect(keys.handleEvent({ key: 'x' })).toBe(true);
        off();
        expect(keys.handleEvent({ key: 'x' })).toBe(false);
    });

    test('attach never binds twice; detach removes the document listener', () => {
        const keys = createKeyDispatcher();
        const seen = jest.fn(() => true);
        keys.register(10, seen);
        keys.attach(document);
        keys.attach(document);
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'a' }));
        expect(seen).toHaveBeenCalledTimes(1);
        keys.detach();
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'a' }));
        expect(seen).toHaveBeenCalledTimes(1);
    });

    test('registerViewerNavKeys returns a handle whose destroy unregisters the keys', () => {
        const keys = createKeyDispatcher();
        const viewer = { next: jest.fn(), prev: jest.fn(), allowZoom: true };
        const nav = registerViewerNavKeys(keys, viewer, null);
        expect(keys.handleEvent({ key: 'ArrowRight', target: document.body })).toBe(true);
        nav.destroy();
        expect(keys.handleEvent({ key: 'ArrowRight', target: document.body })).toBe(false);
        expect(viewer.next).toHaveBeenCalledTimes(1);
    });
});

describe('KEY_PRIORITY', () => {
    test('is one ascending ladder without duplicates, and the viewer keys default to their slot', () => {
        const values = Object.values(KEY_PRIORITY);
        expect(values).toEqual([...values].sort((a, b) => a - b));
        expect(new Set(values).size).toBe(values.length);
        const keys = createKeyDispatcher();
        const order = [];
        keys.register(KEY_PRIORITY.viewerNav + 1, () => (order.push('after'), false));
        registerViewerNavKeys(keys, { next: jest.fn(), allowZoom: true }, null);
        keys.register(KEY_PRIORITY.viewerNav - 1, () => (order.push('before'), false));
        keys.handleEvent({ key: 'ArrowRight', target: document.body });
        expect(order).toEqual(['before']);
    });
});
