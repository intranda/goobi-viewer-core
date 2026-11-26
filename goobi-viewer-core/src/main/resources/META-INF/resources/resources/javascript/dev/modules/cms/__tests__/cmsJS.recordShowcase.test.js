/**
 * Step buttons of the record showcase: a button that holds the focus is not switched off under it.
 */
const recordShowcase = require('../cmsJS.recordShowcase.js');

const LAST_PAGE = 4;

/** Builds a showcase with its controls and a Swiper stub that is connected to them. */
function createShowcase() {
    document.body.innerHTML = `
        <section class="cms-record-showcase">
            <div class="swiper"><div class="swiper-wrapper" id="rail"></div></div>
            <div class="cms-record-showcase__controls">
                <div class="cms-record-showcase__progress"></div>
                <input type="range" class="cms-record-showcase__scrubber" />
                <button type="button" class="cms-record-showcase__step--prev" aria-label="Back"></button>
                <button type="button" class="cms-record-showcase__step--next" aria-label="Next"></button>
            </div>
        </section>`;
    const handlers = {};
    const swiper = {
        el: document.querySelector('.swiper'),
        wrapperEl: document.getElementById('rail'),
        params: { navigation: {}, a11y: {}, slidesPerView: 2, slidesPerGroup: 1, speed: 300 },
        originalParams: { navigation: {}, a11y: {} },
        slides: Array.from({ length: LAST_PAGE + 2 }, () => document.createElement('div')),
        snapGrid: Array.from({ length: LAST_PAGE + 1 }, (_, index) => index * 100),
        snapIndex: 0,
        activeIndex: 0,
        isBeginning: true,
        isEnd: false,
        isLocked: false,
        on: (names, handler) => names.split(' ').forEach((name) => (handlers[name] = [...(handlers[name] || []), handler])),
        emit: (name) => (handlers[name] || []).forEach((handler) => handler(swiper)),
        slideTo: jest.fn(),
        update: jest.fn(),
        destroy: jest.fn(),
    };
    recordShowcase.init(swiper);
    swiper.emit('afterInit');
    const prev = document.querySelector('.cms-record-showcase__step--prev');
    const next = document.querySelector('.cms-record-showcase__step--next');
    return { swiper, prev, next };
}

/**
 * Moves the Swiper stub to a page the way Swiper does: its navigation switches the buttons off before the events fire,
 * and the browser takes the focus away from a button that is switched off.
 * @returns {boolean} whether the focus is still on the element that had it
 */
function showPage(showcase, page) {
    const { swiper, prev, next } = showcase;
    Object.assign(swiper, { snapIndex: page, activeIndex: page, isBeginning: page === 0, isEnd: page === LAST_PAGE });
    prev.disabled = swiper.isBeginning;
    next.disabled = swiper.isEnd;
    const focused = document.activeElement;
    let focusLost = Boolean(focused.disabled);
    const reported = jest.spyOn(document, 'activeElement', 'get').mockImplementation(() => (focusLost ? document.body : focused));
    focused.focus = () => (focusLost = false);
    if (focusLost) {
        focused.dispatchEvent(new FocusEvent('blur'));
    }
    swiper.emit(swiper.isBeginning || swiper.isEnd ? 'toEdge' : 'fromEdge');
    swiper.emit('setTranslate');
    delete focused.focus;
    reported.mockRestore();
    return !focusLost;
}

const state = (button) => ({
    disabled: button.disabled,
    ariaDisabled: button.getAttribute('aria-disabled'),
    marked: button.classList.contains('swiper-button-disabled'),
});
const OFF = { disabled: true, ariaDisabled: 'true', marked: true };
const ON = { disabled: false, ariaDisabled: 'false', marked: false };

beforeAll(() => {
    window.matchMedia = () => ({ matches: false, addEventListener: () => {}, removeEventListener: () => {} });
});

describe('cmsJS.recordShowcase step buttons', () => {
    test('the button that leads out of the row is switched off', () => {
        const showcase = createShowcase();
        expect(state(showcase.prev)).toEqual(OFF);
        expect(state(showcase.next)).toEqual(ON);
        showPage(showcase, LAST_PAGE);
        expect(state(showcase.prev)).toEqual(ON);
        expect(state(showcase.next)).toEqual(OFF);
    });

    test('a button that holds the focus stays focusable at the end and reports itself as unavailable', () => {
        const showcase = createShowcase();
        showcase.next.focus();
        expect(showPage(showcase, LAST_PAGE)).toBe(true);
        expect(state(showcase.next)).toEqual({ disabled: false, ariaDisabled: 'true', marked: true });
    });

    test('the same holds for the back button at the start of the row', () => {
        const showcase = createShowcase();
        showPage(showcase, 1);
        showcase.prev.focus();
        expect(showPage(showcase, 0)).toBe(true);
        expect(state(showcase.prev)).toEqual({ disabled: false, ariaDisabled: 'true', marked: true });
    });

    test('the edge event alone is enough to switch the button in use back on', () => {
        const { swiper, next } = createShowcase();
        next.focus();
        Object.assign(swiper, { snapIndex: LAST_PAGE, activeIndex: LAST_PAGE, isBeginning: false, isEnd: true });
        next.disabled = true;
        swiper.emit('toEdge');
        expect(state(next)).toEqual({ disabled: false, ariaDisabled: 'true', marked: true });
    });

    test('a focus that has moved on is not pulled back', () => {
        const showcase = createShowcase();
        const { swiper, prev, next } = showcase;
        next.focus();
        Object.assign(swiper, { snapIndex: LAST_PAGE, activeIndex: LAST_PAGE, isBeginning: false, isEnd: true });
        next.disabled = true;
        prev.disabled = false;
        prev.focus();
        swiper.emit('toEdge');
        expect(document.activeElement).toBe(prev);
        expect(state(next)).toEqual(OFF);
    });

    test('the button is switched off once the focus has left it', () => {
        const showcase = createShowcase();
        showcase.next.focus();
        showPage(showcase, LAST_PAGE);
        showcase.prev.focus();
        expect(state(showcase.next)).toEqual(OFF);
    });

    test('the button keeps its state while the window is in the background', () => {
        const showcase = createShowcase();
        showcase.next.focus();
        showPage(showcase, LAST_PAGE);
        showcase.next.dispatchEvent(new FocusEvent('blur'));
        expect(state(showcase.next)).toEqual({ disabled: false, ariaDisabled: 'true', marked: true });
    });

    test('a destroyed showcase no longer listens on its buttons', () => {
        const showcase = createShowcase();
        showcase.next.focus();
        showPage(showcase, LAST_PAGE);
        showcase.swiper.emit('destroy');
        showcase.prev.focus();
        expect(showcase.next.disabled).toBe(false);
    });
});
