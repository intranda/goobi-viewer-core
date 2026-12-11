/**
 * The vertical page slider of the NER facetting (viewerJS.nerFacetting.js) as assistive
 * technology sees it. Page 1 sits at the top of the slider, so the slider value runs
 * against the page number; the handle has to announce the page and its section.
 */

const fs = require('fs');
const path = require('path');

const MODULES = path.resolve(__dirname, '..');
const LIBS = path.resolve(__dirname, '../../../../libs');
const PAGE_COUNT = 40;

/** Runs a script in the global (jsdom window) scope, like a script tag. */
function loadScript(file) {
    (0, eval)(fs.readFileSync(file, 'utf-8'));
}

beforeAll(() => {
    loadScript(path.join(LIBS, 'jqueryUi/jquery-ui.min.js'));
    require('../viewerJS.uiSlider.js');

    // Only the call for the whole work answers (its page count); tag calls stay pending.
    global.viewerJS = {
        localStoragePossible: true,
        helper: {
            getRemoteData: (url) => (url.endsWith('/ner/tags/') ? Promise.resolve({ pages: new Array(PAGE_COUNT) }) : new Promise(() => {})),
            renderAlert: () => '',
        },
    };
    loadScript(path.join(MODULES, 'viewerJS.nerFacetting.js'));
});

let slider;

beforeEach(async () => {
    sessionStorage.clear();
    document.body.innerHTML = `
        <ul><li><a id="sectionTrigger"></a></li></ul>
        <select class="set-tag-range section"><option value="5">5</option></select>
        <div id="sliderScale"><span class="scale-page end"></span><div id="sliderVertical"></div></div>
        <div id="sectionTags"></div>`;

    viewerJS.nerFacetting.init({
        currentPage: 'nerfacetting',
        workId: 'PPN123',
        sectionTrigger: '#sectionTrigger',
        setTagRange: '.set-tag-range',
        setTagRangeSection: '.set-tag-range.section',
        slider: '#sliderVertical',
        sliderScale: '#sliderScale',
        sectionTags: '#sectionTags',
        sliderHandle: '#sliderVertical .ui-slider-handle',
        msg: { page: 'Page', pages: 'Pages', setSection: 'Choose section' },
    });
    // opens the section tab with sections of 5 pages, which builds the slider
    $('#sectionTrigger').trigger('click');
    await new Promise((resolve) => setTimeout(resolve, 0));

    slider = document.getElementById('sliderVertical');
});

afterEach(() => {
    document.body.innerHTML = '';
});

describe('viewerJS.nerFacetting page slider', () => {
    test('should expose the handle as a labelled vertical slider over the pages of the work', () => {
        const handle = slider.querySelector('.ui-slider-handle');

        expect(handle.getAttribute('role')).toBe('slider');
        expect(handle.getAttribute('aria-label')).toBe('Choose section');
        expect(handle.getAttribute('aria-orientation')).toBe('vertical');
        expect(handle.getAttribute('aria-valuemin')).toBe('1');
        expect(handle.getAttribute('aria-valuemax')).toBe(String(PAGE_COUNT));
    });

    test('should start on page 1 and announce the section of pages around it', () => {
        const handle = slider.querySelector('.ui-slider-handle');

        expect(handle.getAttribute('aria-valuenow')).toBe('1');
        expect(handle.getAttribute('aria-valuetext')).toBe('Pages 1–6');
    });

    test('should announce the page and section the handle is moved to', () => {
        // the slider value counts from the bottom: page 11 of 40
        $(slider).slider('value', PAGE_COUNT + 1 - 11);
        const handle = slider.querySelector('.ui-slider-handle');

        expect(handle.getAttribute('aria-valuenow')).toBe('11');
        expect(handle.getAttribute('aria-valuetext')).toBe('Pages 9–14');
    });

    test('should keep the section within the work at its end', () => {
        $(slider).slider('value', 1);

        expect(slider.querySelector('.ui-slider-handle').getAttribute('aria-valuetext')).toBe('Pages 35–40');
    });

    test('should let the page scroll sideways across the vertical slider on touch screens', () => {
        expect(slider.style.touchAction).toBe('pan-x');
    });
});
