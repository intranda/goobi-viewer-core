/**
 * Behaviour of the year range sliders (chronologySlider.tag, timematrix.tag) in
 * left-to-right and right-to-left layouts, as a user sees it: where the handles
 * and the range bar sit, which years a click or a typed year selects.
 *
 * The jQuery UI files are loaded exactly as includes/templateHeads/js.xhtml loads
 * them for the default template, so the tests follow whatever slider
 * implementation the pages actually ship. Expectations are visual: positions are
 * percentages from the left edge of the track, independent of how the slider
 * stores its values internally.
 *
 * jsdom has no layout. The track gets an inline width of 200px, which jQuery
 * reads back through getComputedStyle; its offset is 0, so a click at
 * pageX = 2 * p hits p percent of the track.
 */

const fs = require('fs');
const path = require('path');
const compiler = require('riot-compiler');

global.viewerJS = require('../../modules/viewer/viewerJS.helper.js');

const RESOURCES = path.resolve(__dirname, '../../../..');
const TRACK_WIDTH = 200;

/** Loads the jQuery UI files that js.xhtml includes on pages using the given template. */
function loadShippedJqueryUi(template) {
    const jsXhtml = fs.readFileSync(path.join(RESOURCES, 'includes/templateHeads/js.xhtml'), 'utf-8');
    const entry = /\['([^']+)',\s*\[([^\]]*)\],\s*'([^']+)'\s*\]/g;
    let match;
    while ((match = entry.exec(jsXhtml)) !== null) {
        const [, name, excluded, file] = match;
        if (name.startsWith('jqueryUI') && !excluded.includes(`'${template}'`)) {
            // Indirect eval runs the library in the global (jsdom window) scope, like a script tag.
            (0, eval)(fs.readFileSync(path.join(RESOURCES, '..', file), 'utf-8'));
        }
    }
}

/** Compiles a riot tag and returns its script function. */
function loadTagScript(file) {
    const compiled = compiler.compile(fs.readFileSync(path.resolve(__dirname, '..', file), 'utf-8'));
    let scriptFn;
    new Function('riot', compiled)({ tag2: (name, tmpl, css, attrs, fn) => (scriptFn = fn) });
    return scriptFn;
}

/** Runs a tag script on a minimal riot tag context whose events can be fired by hand. */
function createTag(scriptFn, opts, refs) {
    const handlers = {};
    const ctx = {
        opts,
        refs,
        on: (name, fn) => (handlers[name] = handlers[name] || []).push(fn),
        fire: (name) => (handlers[name] || []).forEach((fn) => fn.call(ctx)),
        update: () => ctx.fire('updated'),
    };
    scriptFn.call(ctx, opts);
    return ctx;
}

/** Visual left edge of a handle in percent of the track. */
function handlePosition(handle) {
    return parseFloat(handle.style.left);
}

/** Visual positions of all handles, left to right. */
function handlePositions($slider) {
    return $slider
        .find('.ui-slider-handle')
        .toArray()
        .map(handlePosition)
        .sort((a, b) => a - b);
}

/** Visual extent [left, right] of the range bar in percent of the track. */
function rangeExtent($slider) {
    const style = $slider.find('.ui-slider-range')[0].style;
    const width = parseFloat(style.width);
    const left = style.left ? parseFloat(style.left) : 100 - parseFloat(style.right) - width;
    return [left, left + width];
}

/** Clicks the track at the given visual position (percent from the left). */
function clickTrack($slider, percent) {
    const pageX = (TRACK_WIDTH * percent) / 100;
    $slider.trigger($.Event('mousedown', { which: 1, pageX, pageY: 0 }));
    $(document).trigger($.Event('mouseup', { which: 1, pageX, pageY: 0 }));
}

/** Presses and releases a key on the handle sitting at the given visual position. */
function pressKeyOnHandleAt($slider, percent, keyCode) {
    const handle = $slider
        .find('.ui-slider-handle')
        .toArray()
        .find((h) => Math.abs(handlePosition(h) - percent) < 1e-6);
    $(handle).trigger($.Event('keydown', { keyCode }));
    $(handle).trigger($.Event('keyup', { keyCode }));
}

function expectPositions(actual, expected) {
    expect(actual).toHaveLength(expected.length);
    expected.forEach((value, i) => expect(actual[i]).toBeCloseTo(value, 5));
}

beforeAll(() => loadShippedJqueryUi('template'));

afterEach(() => {
    document.body.innerHTML = '';
    sessionStorage.clear();
});

const YEARS = [1900, 1910, 1920, 1930, 1940, 1950, 1960, 1970, 1980, 1990, 2000];

/*
 * Both sliders start with the range 1910-1960 on a scale 1900-2000. Left to
 * right, 1910 sits at 10 % and 1960 at 60 %; right to left the scale is
 * mirrored, so 1910 sits at 90 % and 1960 at 40 %. The arrow key pointing
 * towards the later years is the right arrow in LTR and the left one in RTL.
 */
const ARROW_LEFT = 37;
const ARROW_RIGHT = 39;
const LAYOUTS = [
    {
        dir: 'ltr',
        positions: [10, 60],
        nearEarliest: 2,
        nearLatest: 98,
        laterKey: ARROW_RIGHT,
        earlierKey: ARROW_LEFT,
        position: (year) => year - 1900,
    },
    {
        dir: 'rtl',
        positions: [40, 90],
        nearEarliest: 98,
        nearLatest: 2,
        laterKey: ARROW_LEFT,
        earlierKey: ARROW_RIGHT,
        position: (year) => 100 - (year - 1900),
    },
];

describe.each(LAYOUTS)('chronologySlider.tag ($dir)', (layout) => {
    const scriptFn = loadTagScript('chronologySlider.tag');
    let $slider;
    let refs;
    let submit;

    beforeEach(() => {
        document.body.innerHTML = `
            <div dir="${layout.dir}">
                <input id="valueInput" />
                <button id="updateFacet" type="button"></button>
                <input id="inputStart" />
                <input id="inputEnd" />
                <div id="slider" style="width: ${TRACK_WIDTH}px"></div>
            </div>`;
        refs = {
            slider: document.getElementById('slider'),
            inputStart: document.getElementById('inputStart'),
            inputEnd: document.getElementById('inputEnd'),
        };
        submit = jest.fn();
        document.getElementById('updateFacet').addEventListener('click', submit);
        const tag = createTag(
            scriptFn,
            {
                yearList: JSON.stringify(YEARS),
                startYear: '1910',
                endYear: '1960',
                loader: 'loader',
                msg: {},
                valueInput: 'valueInput',
                updateFacet: 'updateFacet',
            },
            refs
        );
        tag.fire('mount');
        $slider = $(refs.slider);
    });

    test('should place the handles at the selected years', () => {
        expectPositions(handlePositions($slider), layout.positions);
    });

    test('should span the range bar between the selected years', () => {
        expectPositions(rangeExtent($slider), layout.positions);
    });

    test('should select the earliest year when the track is clicked at its early end', () => {
        clickTrack($slider, layout.nearEarliest);

        expect(refs.inputStart.value).toBe('1900');
        expect(refs.inputEnd.value).toBe('1960');
        expect(document.getElementById('valueInput').value).toBe('[1900 TO 1960]');
        expect(submit).toHaveBeenCalledTimes(1);
    });

    test('should select the latest year when the track is clicked at its late end', () => {
        clickTrack($slider, layout.nearLatest);

        expect(refs.inputStart.value).toBe('1910');
        expect(refs.inputEnd.value).toBe('2000');
        expect(document.getElementById('valueInput').value).toBe('[1910 TO 2000]');
    });

    test('should move the start handle to a typed start year', () => {
        $(refs.inputStart).val('1930').trigger('change');

        expectPositions(
            handlePositions($slider),
            [layout.position(1930), layout.position(1960)].sort((a, b) => a - b)
        );
        expect(document.getElementById('valueInput').value).toBe('[1930 TO 1960]');
        expect(submit).toHaveBeenCalledTimes(1);
    });

    test('should move the end handle to a typed end year', () => {
        $(refs.inputEnd).val('1980').trigger('change');

        expectPositions(
            handlePositions($slider),
            [layout.position(1910), layout.position(1980)].sort((a, b) => a - b)
        );
        expect(document.getElementById('valueInput').value).toBe('[1910 TO 1980]');
        expect(submit).toHaveBeenCalledTimes(1);
    });

    test('should move the start year to the next later year with the arrow key pointing towards later years', () => {
        pressKeyOnHandleAt($slider, layout.position(1910), layout.laterKey);

        expect(refs.inputStart.value).toBe('1920');
        expect(document.getElementById('valueInput').value).toBe('[1920 TO 1960]');
        expect(submit).toHaveBeenCalledTimes(1);
    });

    test('should move the end year to the next earlier year with the arrow key pointing towards earlier years', () => {
        pressKeyOnHandleAt($slider, layout.position(1960), layout.earlierKey);

        expect(refs.inputEnd.value).toBe('1950');
        expect(document.getElementById('valueInput').value).toBe('[1910 TO 1950]');
    });
});

describe.each(LAYOUTS)('timematrix.tag ($dir)', (layout) => {
    const scriptFn = loadTagScript('timematrix.tag');
    let $slider;
    let refs;
    let tag;

    beforeEach(() => {
        document.body.innerHTML = `
            <div dir="${layout.dir}">
                <input id="inputStartYear" />
                <input id="inputEndYear" />
                <div id="slider" style="width: ${TRACK_WIDTH}px"></div>
            </div>`;
        refs = {
            sliderRange: document.getElementById('slider'),
            inputStartYear: document.getElementById('inputStartYear'),
            inputEndYear: document.getElementById('inputEndYear'),
        };
        tag = createTag(scriptFn, { msg: {} }, refs);
        tag.updateTimeMatrix = { next: jest.fn() };
        tag.initSlider(null, 1910, 1960, 1900, 2000);
        $slider = $(refs.sliderRange);
    });

    test('should place the handles at the selected years', () => {
        expectPositions(handlePositions($slider), layout.positions);
    });

    test('should span the range bar between the selected years', () => {
        expectPositions(rangeExtent($slider), layout.positions);
    });

    test('should select an early year when the track is clicked near its early end', () => {
        clickTrack($slider, layout.nearEarliest);

        expect(refs.inputStartYear.value).toBe('1902');
        expect(refs.inputEndYear.value).toBe('1960');
        expect(tag.updateTimeMatrix.next).toHaveBeenCalledTimes(1);
        expect(JSON.parse(sessionStorage.getItem('viewer_timematrix'))).toEqual(expect.objectContaining({ startYear: 1902, endYear: 1960 }));
    });

    test('should select a late year when the track is clicked near its late end', () => {
        clickTrack($slider, layout.nearLatest);

        expect(refs.inputStartYear.value).toBe('1910');
        expect(refs.inputEndYear.value).toBe('1998');
        expect(tag.startYear).toBe(1910);
        expect(tag.endYear).toBe(1998);
    });

    test('should move the start year one year later with the arrow key pointing towards later years', () => {
        pressKeyOnHandleAt($slider, layout.position(1910), layout.laterKey);

        expect(refs.inputStartYear.value).toBe('1911');
        expect(refs.inputEndYear.value).toBe('1960');
        expect(tag.updateTimeMatrix.next).toHaveBeenCalledTimes(1);
    });
});
