/**
 * Unit tests for the image-filter rendering adapter: every active filter runs
 * exactly once per drawn frame, regardless of how often the library re-opens.
 * Regression guard for the compounding bug (contrast^N after N double-page
 * toggles) caused by the library stacking event forwarders per load().
 */
import { jest } from '@jest/globals';
import { bindImageFiltersRendering, filterConfigFrom } from '../ui/ivImageFilters.mjs';
import { Emitter } from '../engine/ivViewer.mjs';

function fakeOsd() {
    const handlers = {};
    return {
        _handlers: handlers,
        addHandler(name, fn) {
            (handlers[name] = handlers[name] || []).push(fn);
        },
        fire(name) {
            (handlers[name] || []).forEach((fn) => fn());
        },
        forceRedraw: jest.fn(),
    };
}

function setup() {
    const osd = fakeOsd();
    const imageData = { data: 'pixels' };
    const context = {
        canvas: { width: 10, height: 5 },
        getImageData: jest.fn(() => imageData),
        putImageData: jest.fn(),
    };
    const image = { openseadragon: osd, getCanvasContext: () => context };
    const viewer = {
        viewer: image,
        onOpen: new Emitter(),
        onReset: new Emitter(),
        redraw: () => osd.forceRedraw(),
        getCanvasContext: () => context,
        onFrame: (fn) => {
            osd.addHandler('update-viewport', fn);
            return () => {};
        },
    };
    const filterA = { filterMethod: jest.fn((d) => d) };
    const filterB = { filterMethod: jest.fn(() => undefined) };
    const tag = { filters: [filterA, filterB] };
    bindImageFiltersRendering(viewer, tag);
    return { osd, context, image, viewer, filterA, filterB, tag };
}

describe('bindImageFiltersRendering', () => {
    test('start/close toggle the active set and force a redraw; isActive reflects it', () => {
        const { osd, filterA } = setup();
        expect(filterA.isActive()).toBe(false);
        filterA.start();
        expect(filterA.isActive()).toBe(true);
        expect(osd.forceRedraw).toHaveBeenCalledTimes(1);
        filterA.close();
        expect(filterA.isActive()).toBe(false);
        expect(osd.forceRedraw).toHaveBeenCalledTimes(2);
    });

    test('each active filter runs exactly once per update-viewport event', () => {
        const { osd, context, filterA, filterB } = setup();
        filterA.start();
        filterB.start();
        osd.fire('update-viewport');
        expect(filterA.filterMethod).toHaveBeenCalledTimes(1);
        expect(filterB.filterMethod).toHaveBeenCalledTimes(1);
        expect(context.putImageData).toHaveBeenCalledTimes(1);
        osd.fire('update-viewport');
        expect(filterA.filterMethod).toHaveBeenCalledTimes(2);
        expect(context.putImageData).toHaveBeenCalledTimes(2);
    });

    test('renders through the engine frame hook exactly once per registration', () => {
        const { osd, filterA } = setup();
        filterA.start();
        expect(osd._handlers['update-viewport']).toHaveLength(1);
    });

    test('without active filters the frame handler does not touch the canvas', () => {
        const { osd, context } = setup();
        osd.fire('update-viewport');
        expect(context.getImageData).not.toHaveBeenCalled();
        expect(context.putImageData).not.toHaveBeenCalled();
    });

    test('a filterMethod returning nothing keeps the previous image data (data = f(data) || data)', () => {
        const { osd, context, filterA, filterB } = setup();
        filterB.start();
        filterA.start();
        osd.fire('update-viewport');
        expect(filterA.filterMethod).toHaveBeenCalledWith({ data: 'pixels' });
        expect(context.putImageData).toHaveBeenCalledWith({ data: 'pixels' }, 0, 0);
    });
});

describe('setupImmersivePopoverA11y', () => {
    const getClientRects = HTMLElement.prototype.getClientRects;
    const realPopover = window.$.fn.popover;

    beforeEach(() => {
        HTMLElement.prototype.getClientRects = function () {
            return this.hasAttribute('data-invisible') ? [] : [{}];
        };
    });

    afterEach(() => {
        HTMLElement.prototype.getClientRects = getClientRects;
        window.$.fn.popover = realPopover;
        document.body.innerHTML = '';
    });

    function openPopover(body) {
        document.body.innerHTML = `
            <button data-popover-element="#immersiveCitationPopover" aria-describedby="pop1" aria-expanded="false" aria-label="Zitieren"></button>
            <div id="pop1" class="popover show" role="tooltip">${body}</div>`;
        const trigger = document.querySelector('[data-popover-element]');
        window.$.fn.popover = jest.fn();
        return { trigger, pop: document.getElementById('pop1') };
    }

    const press = (target, key, init = {}) => {
        const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
        target.dispatchEvent(event);
        return event;
    };

    test('focus goes to the first control that is rendered, not to a hidden one before it', async () => {
        const { setupImmersivePopoverA11y } = await import('../ui/ivImageFilters.mjs');
        const { trigger } = openPopover('<span tabindex="0" data-invisible id="hiddenTitle">Zitieren</span><button id="copy">URN</button>');
        const a11y = setupImmersivePopoverA11y();
        window.$(trigger).trigger('shown.bs.popover');
        expect(document.activeElement.id).toBe('copy');
        a11y.destroy();
    });

    test('Tab past the last control and Shift+Tab before the first close the popover and return to the trigger', async () => {
        const { setupImmersivePopoverA11y } = await import('../ui/ivImageFilters.mjs');
        const { trigger, pop } = openPopover('<button id="first">A</button><button id="last">B</button>');
        const a11y = setupImmersivePopoverA11y();
        window.$(trigger).trigger('shown.bs.popover');
        const last = document.getElementById('last');
        expect(press(document.getElementById('first'), 'Tab').defaultPrevented).toBe(false);
        last.focus();
        expect(press(last, 'Tab').defaultPrevented).toBe(true);
        expect(window.$.fn.popover).toHaveBeenCalledWith('hide');
        expect(document.activeElement).toBe(trigger);
        document.getElementById('first').focus();
        expect(press(document.getElementById('first'), 'Tab', { shiftKey: true }).defaultPrevented).toBe(true);
        expect(document.activeElement).toBe(trigger);
        pop.remove();
        a11y.destroy();
    });

    test('binds the Escape handler once per popover element and moves focus into it on every show', async () => {
        const { setupImmersivePopoverA11y } = await import('../ui/ivImageFilters.mjs');
        document.body.innerHTML = `
            <button data-popover-element="#immersiveSharePopover" aria-describedby="pop1" aria-expanded="false" aria-label="Teilen"></button>
            <div id="pop1" class="popover show" role="tooltip"><a href="#" id="link">x</a></div>`;
        const trigger = document.querySelector('[data-popover-element]');
        const pop = document.getElementById('pop1');
        const addListener = jest.spyOn(pop, 'addEventListener');
        const a11y = setupImmersivePopoverA11y();
        window.$(trigger).trigger('shown.bs.popover');
        window.$(trigger).trigger('shown.bs.popover');
        expect(addListener.mock.calls.filter((c) => c[0] === 'keydown')).toHaveLength(1);
        expect(trigger.getAttribute('aria-expanded')).toBe('true');
        expect(pop.getAttribute('role')).toBe('dialog');
        expect(pop.getAttribute('aria-label')).toBe('Teilen');
        expect(document.activeElement).toBe(document.getElementById('link'));
        a11y.destroy();
        window.$(trigger).trigger('hidden.bs.popover');
        expect(trigger.getAttribute('aria-expanded')).toBe('true');
    });
});

describe('setupImageFilters', () => {
    const realPopover = window.$.fn.popover;
    let tag;

    function mountFilter({ originClean = true } = {}) {
        document.body.innerHTML = `<button data-popover-element="#immersiveFilterPopover"></button><imagefilters data-label-brightness="Helligkeit" data-label-clear-all="Zurücksetzen"></imagefilters>`;
        tag = { filters: [], resetAll: jest.fn(), unmount: jest.fn() };
        global.riot = { mount: jest.fn(() => [tag]) };
        window.$.fn.popover = jest.fn();
        const osd = fakeOsd();
        const viewer = {
            viewer: { isOriginClean: () => originClean },
            onOpen: new Emitter(),
            onReset: new Emitter(),
            redraw: jest.fn(),
            getCanvasContext: () => null,
            onFrame: (fn) => (osd.addHandler('update-viewport', fn), () => {}),
        };
        return { viewer, btn: document.querySelector('[data-popover-element]') };
    }

    afterEach(() => {
        window.$.fn.popover = realPopover;
        delete global.riot;
        document.body.innerHTML = '';
    });

    test('mounts the riot tag once on the first popover show, resets it with the view, unmounts on destroy', async () => {
        const { setupImageFilters } = await import('../ui/ivImageFilters.mjs');
        const { viewer, btn } = mountFilter();
        const filters = setupImageFilters(viewer);
        window.$(btn).trigger('shown.bs.popover');
        window.$(btn).trigger('shown.bs.popover');
        expect(global.riot.mount).toHaveBeenCalledTimes(1);
        expect(global.riot.mount.mock.calls[0][1]).toEqual(
            expect.objectContaining({
                image: viewer.viewer,
                config: expect.objectContaining({
                    filters: expect.objectContaining({ brightness: { label: 'Helligkeit' }, blur: { visible: false } }),
                    messages: { clearAll: 'Zurücksetzen' },
                }),
            })
        );
        expect(window.$.fn.popover).toHaveBeenCalledWith('update');
        viewer.onReset.emit();
        expect(tag.resetAll).toHaveBeenCalledTimes(1);
        filters.destroy();
        expect(tag.unmount).toHaveBeenCalledWith(true);
        window.$(btn).trigger('shown.bs.popover');
        expect(global.riot.mount).toHaveBeenCalledTimes(1);
    });

    test('a tainted canvas hides the filter button instead of mounting', async () => {
        const { setupImageFilters } = await import('../ui/ivImageFilters.mjs');
        const { viewer, btn } = mountFilter({ originClean: false });
        setupImageFilters(viewer);
        window.$(btn).trigger('shown.bs.popover');
        expect(global.riot.mount).not.toHaveBeenCalled();
        expect(window.$.fn.popover).toHaveBeenCalledWith('hide');
        expect(btn.hidden).toBe(true);
    });
});

describe('filterConfigFrom', () => {
    test('maps the data-label attributes to the riot config, keeps blur hidden and leaves missing labels to the tag defaults', () => {
        document.body.innerHTML = `<imagefilters data-label-brightness="Helligkeit" data-label-bitonal="Bitonal" data-label-rotate="Farbdrehung" data-label-clear-all="Zurücksetzen"></imagefilters>`;
        const config = filterConfigFrom(document.querySelector('imagefilters').dataset);
        expect(config.filters.brightness).toEqual({ label: 'Helligkeit' });
        expect(config.filters.threshold).toEqual({ label: 'Bitonal' });
        expect(config.filters.hue).toEqual({ label: 'Farbdrehung' });
        expect(config.filters.contrast).toEqual({});
        expect(config.filters.blur).toEqual({ visible: false });
        expect(config.messages).toEqual({ clearAll: 'Zurücksetzen' });
        expect(Object.keys(config.filters).sort()).toEqual(['blur', 'brightness', 'contrast', 'grayscale', 'hue', 'invert', 'saturate', 'sharpen', 'threshold']);
        document.body.innerHTML = '';
    });
});
