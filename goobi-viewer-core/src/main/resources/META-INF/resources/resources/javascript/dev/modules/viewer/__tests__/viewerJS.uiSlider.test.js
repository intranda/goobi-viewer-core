/**
 * The extension of the jQuery UI slider in viewerJS.uiSlider.js: touch input through
 * pointer events, no change event for a press without a change, ARIA attributes.
 * The range sliders of the chronology widget and the time matrix are tested in
 * tags/__tests__/rangeSliders.test.js.
 */

const fs = require('fs');
const path = require('path');

const LIBS = path.resolve(__dirname, '../../../../libs');
const TRACK_SIZE = 200;

/** Dispatches a pointer event (jsdom has no PointerEvent) at the given page coordinates. */
function pointer(target, type, x, y, { pointerType = 'touch', pointerId = 1, isPrimary = true } = {}) {
    const event = new MouseEvent(type, { bubbles: true, cancelable: true, clientX: x, clientY: y, button: 0 });
    Object.defineProperties(event, {
        pointerType: { value: pointerType },
        pointerId: { value: pointerId },
        isPrimary: { value: isPrimary },
        pageX: { value: x },
        pageY: { value: y },
    });
    target.dispatchEvent(event);
    return event;
}

let viewerJS;

beforeAll(() => {
    // Indirect eval runs the library in the global (jsdom window) scope, like a script tag.
    (0, eval)(fs.readFileSync(path.join(LIBS, 'jqueryUi/jquery-ui.min.js'), 'utf-8'));
    viewerJS = require('../viewerJS.uiSlider.js');
});

let element;

beforeEach(() => {
    document.body.innerHTML = `<div id="slider" style="width: ${TRACK_SIZE}px; height: ${TRACK_SIZE}px"></div>`;
    element = document.getElementById('slider');
});

afterEach(() => {
    document.body.innerHTML = '';
});

describe('viewerJS.uiSlider', () => {
    test('should extend the slider only once', () => {
        const Slider = $.ui.slider;
        viewerJS.uiSlider.extend($);
        expect($.ui.slider).toBe(Slider);
    });

    test('should leave a page without jQuery UI alone', () => {
        expect(() => viewerJS.uiSlider.extend({})).not.toThrow();
        expect(() => viewerJS.uiSlider.extend(undefined)).not.toThrow();
    });

    test('should let the page scroll across a horizontal slider and sideways across a vertical one', () => {
        $(element).slider();
        expect(element.style.touchAction).toBe('pan-y');

        $(element).slider('option', 'orientation', 'vertical');
        expect(element.style.touchAction).toBe('pan-x');
    });

    test('should add no ARIA attributes without handle labels', () => {
        $(element).slider({ min: 0, max: 10, value: 5 });
        expect(element.querySelector('.ui-slider-handle').hasAttribute('role')).toBe(false);
    });

    test('should describe a single handle with its label, value and bounds', () => {
        $(element).slider({
            min: 1,
            max: 100,
            value: 40,
            orientation: 'vertical',
            handleLabels: ['Page'],
            ariaValueText: (value) => `Page ${value} of 100`,
        });
        const handle = element.querySelector('.ui-slider-handle');

        expect(handle.getAttribute('role')).toBe('slider');
        expect(handle.getAttribute('aria-label')).toBe('Page');
        expect(handle.getAttribute('aria-valuemin')).toBe('1');
        expect(handle.getAttribute('aria-valuemax')).toBe('100');
        expect(handle.getAttribute('aria-valuenow')).toBe('40');
        expect(handle.getAttribute('aria-valuetext')).toBe('Page 40 of 100');
        expect(handle.getAttribute('aria-orientation')).toBe('vertical');

        $(element).slider('value', 41);
        expect(handle.getAttribute('aria-valuenow')).toBe('41');
        expect(handle.getAttribute('aria-valuetext')).toBe('Page 41 of 100');
    });

    test('should mark the handles of a disabled slider as disabled', () => {
        $(element).slider({ handleLabels: ['Value'] });
        $(element).slider('disable');
        expect(element.querySelector('.ui-slider-handle').getAttribute('aria-disabled')).toBe('true');

        $(element).slider('enable');
        expect(element.querySelector('.ui-slider-handle').hasAttribute('aria-disabled')).toBe(false);
    });

    test('should remove its attributes when the slider is destroyed', () => {
        $(element).slider({ handleLabels: ['Value'] });
        $(element).slider('destroy');
        expect(element.style.touchAction).toBe('');
    });

    test('should move a vertical slider with a finger and report the change once, on release', () => {
        const change = jest.fn();
        // the value grows from the bottom of a vertical slider
        $(element).slider({ orientation: 'vertical', min: 0, max: 100, value: 0, change });

        pointer(element, 'pointerdown', 100, 150);
        pointer(element, 'pointermove', 100, 120);
        pointer(element, 'pointermove', 100, 100);
        expect(change).not.toHaveBeenCalled();
        pointer(element, 'pointerup', 100, 100);

        expect($(element).slider('value')).toBe(50);
        expect(change).toHaveBeenCalledTimes(1);
    });

    test('should treat a small wobble of the finger as a tap', () => {
        const change = jest.fn();
        $(element).slider({ min: 0, max: 100, value: 0, change });

        pointer(element, 'pointerdown', 150, 0);
        pointer(element, 'pointermove', 150 + viewerJS.uiSlider.DRAG_THRESHOLD - 1, 0);
        pointer(element, 'pointerup', 150 + viewerJS.uiSlider.DRAG_THRESHOLD - 1, 0);

        expect($(element).slider('value')).toBe(75);
        expect(change).toHaveBeenCalledTimes(1);
    });

    test('should ignore a second finger', () => {
        const change = jest.fn();
        $(element).slider({ min: 0, max: 100, value: 0, change });

        pointer(element, 'pointerdown', 150, 0, { pointerId: 2, isPrimary: false });
        pointer(element, 'pointerup', 150, 0, { pointerId: 2, isPrimary: false });

        expect($(element).slider('value')).toBe(0);
        expect(change).not.toHaveBeenCalled();
    });

    test('should not react to a finger on a disabled slider', () => {
        const change = jest.fn();
        $(element).slider({ min: 0, max: 100, value: 0, change, disabled: true });

        pointer(element, 'pointerdown', 150, 0);
        pointer(element, 'pointerup', 150, 0);

        expect($(element).slider('value')).toBe(0);
        expect(change).not.toHaveBeenCalled();
    });

    describe('with a handle as wide as on the page', () => {
        const HANDLE_WIDTH = 20;
        // a finger rarely lands on the exact value point, here 8px to its right
        const GRAB = (TRACK_SIZE * 40) / 100 + 8;
        let handle;

        beforeEach(() => {
            $(element).slider({ min: 0, max: 100, value: 40, change: jest.fn() });
            handle = element.querySelector('.ui-slider-handle');
            handle.style.width = `${HANDLE_WIDTH}px`;
            // jsdom has no layout: centre the handle box on its value, as jQuery UI expects
            jest.spyOn($.fn, 'offset').mockImplementation(function () {
                const el = this[0];
                const left = el === handle ? (TRACK_SIZE * parseFloat(handle.style.left)) / 100 - HANDLE_WIDTH / 2 : 0;
                return { left, top: 0 };
            });
        });

        afterEach(() => jest.restoreAllMocks());

        test('should leave the handle where it is when it is tapped off its value point', () => {
            pointer(handle, 'pointerdown', GRAB, 0);
            pointer(handle, 'pointerup', GRAB, 0);

            expect($(element).slider('value')).toBe(40);
            expect($(element).slider('option', 'change')).not.toHaveBeenCalled();
        });

        test('should move the handle by the distance the finger moves, without a jump at the start', () => {
            pointer(handle, 'pointerdown', GRAB, 0);
            pointer(handle, 'pointermove', GRAB + 20, 0);
            pointer(handle, 'pointerup', GRAB + 20, 0);

            expect($(element).slider('value')).toBe(50);
        });
    });

    test('should keep the dragged value when the browser cancels the touch during a drag', () => {
        const change = jest.fn();
        $(element).slider({ min: 0, max: 100, value: 0, change });

        pointer(element, 'pointerdown', 0, 0);
        pointer(element, 'pointermove', 100, 0);
        pointer(element, 'pointercancel', 100, 0);

        expect($(element).slider('value')).toBe(50);
        expect(change).toHaveBeenCalledTimes(1);
    });
});
