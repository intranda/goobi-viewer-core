/**
 * Tests for the accessibility logic of the riot tag tags/slider/slider.tag:
 * hidden slides are inert, autoplay can be stopped, holds while focus is inside
 * the slider and starts paused for visitors who prefer reduced motion.
 *
 * The tag source is compiled with riot-compiler and its script function is run
 * against a minimal mock tag context (see thumbnails.tag.test.js).
 */

const fs = require('fs');
const path = require('path');
const compiler = require('riot-compiler');

const TAG_PATH = path.resolve(__dirname, '../slider/slider.tag');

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

/** Builds a slide element carrying the given Swiper state classes. */
function slideWith(...classes) {
    const slide = document.createElement('div');
    slide.classList.add('swiper-slide', ...classes);
    return slide;
}

/**
 * Creates a tag context with a Swiper stub and runs the tag script on it.
 * @param {Object} config - slides, swiperConfig and reduced-motion preference of the test
 */
function createTag({ slides = [], swiperConfig = { autoplay: { delay: 3000 } }, autoplayPaused = false } = {}) {
    const container = document.createElement('div');
    const toggle = document.createElement('button');
    container.appendChild(toggle);
    const opts = { autoplaypausemessage: 'Pause', autoplayplaymessage: 'Play' };
    const lifecycle = {};
    const ctx = { opts, refs: { container, autoplayToggle: toggle }, lifecycle, on: (name, handler) => (lifecycle[name] = handler) };
    scriptFn.call(ctx, opts);
    ctx.style = { swiperConfig };
    ctx.hasAutoplay = Boolean(swiperConfig.autoplay);
    ctx.autoplayPaused = autoplayPaused;
    ctx.swiper = { slides, on: jest.fn(), autoplay: { start: jest.fn(), stop: jest.fn() } };
    return ctx;
}

describe('slider.tag', () => {
    describe('updateSlideAccess', () => {
        test('keeps every slide in view reachable and makes the others inert', () => {
            const slides = [slideWith('swiper-slide-active', 'swiper-slide-visible'), slideWith('swiper-slide-visible'), slideWith()];
            createTag({ slides }).updateSlideAccess();
            expect(slides.map((slide) => slide.inert)).toEqual([false, false, true]);
        });

        test('leaves only the active slide reachable in a fading slider, where all slides overlap', () => {
            const slides = [slideWith('swiper-slide-active', 'swiper-slide-visible'), slideWith('swiper-slide-visible')];
            createTag({ slides, swiperConfig: { effect: 'fade' } }).updateSlideAccess();
            expect(slides.map((slide) => slide.inert)).toEqual([false, true]);
        });
    });

    describe('initSlideAccess', () => {
        test('follows the slide changes of Swiper, which moves its classes only after slideChange', () => {
            const slides = [slideWith(), slideWith('swiper-slide-active')];
            const tag = createTag({ slides });
            tag.initSlideAccess();
            expect(slides[0].inert).toBe(true);

            const [events, handler] = tag.swiper.on.mock.calls[0];
            expect(events.split(' ')).toEqual(expect.arrayContaining(['slideChange', 'transitionStart', 'transitionEnd', 'resize', 'update']));
            handler();
            expect(slides.map((slide) => slide.inert)).toEqual([true, false]);

            slides[0].classList.add('swiper-slide-active');
            slides[1].classList.remove('swiper-slide-active');
            handler();
            expect(slides.map((slide) => slide.inert)).toEqual([false, true]);
        });

        test('starts paused for visitors who prefer reduced motion and says so on the button', () => {
            const tag = createTag({ autoplayPaused: true });
            tag.initSlideAccess();
            expect(tag.swiper.autoplay.stop).toHaveBeenCalledTimes(1);
            expect(tag.refs.autoplayToggle.classList.contains('-paused')).toBe(true);
            expect(tag.refs.autoplayToggle.getAttribute('aria-label')).toBe('Play');
        });

        test('holds autoplay while focus is inside the slider and continues when it leaves', () => {
            const tag = createTag();
            tag.initSlideAccess();
            tag.refs.container.dispatchEvent(new FocusEvent('focusin'));
            expect(tag.swiper.autoplay.stop).toHaveBeenCalledTimes(1);

            tag.refs.container.dispatchEvent(new FocusEvent('focusout', { relatedTarget: tag.refs.autoplayToggle }));
            expect(tag.swiper.autoplay.start).not.toHaveBeenCalled();

            tag.refs.container.dispatchEvent(new FocusEvent('focusout', { relatedTarget: document.body }));
            expect(tag.swiper.autoplay.start).toHaveBeenCalledTimes(1);
        });

        test('binds the focus listeners once, even when the slider is rebuilt', () => {
            const tag = createTag();
            tag.initSlideAccess();
            tag.initSlideAccess();
            tag.refs.container.dispatchEvent(new FocusEvent('focusin'));
            expect(tag.swiper.autoplay.stop).toHaveBeenCalledTimes(1);
        });

        test('does not touch autoplay in a slider without it', () => {
            const tag = createTag({ swiperConfig: {} });
            tag.initSlideAccess();
            tag.refs.container.dispatchEvent(new FocusEvent('focusin'));
            expect(tag.swiper.autoplay.stop).not.toHaveBeenCalled();
        });
    });

    describe('prepareSlideAccess', () => {
        test('reads autoplay from the style and asks Swiper to mark the slides in view', () => {
            const tag = createTag();
            tag.style = { swiperConfig: { autoplay: { delay: 3000 } } };
            tag.hasAutoplay = undefined;
            tag.prepareSlideAccess();
            expect(tag.hasAutoplay).toBe(true);
            expect(tag.autoplayPaused).toBe(false);
            expect(tag.style.swiperConfig.watchSlidesProgress).toBe(true);
        });

        test('runs when the slider is mounted', () => {
            const tag = createTag();
            tag.opts.styles = { get: () => ({ swiperConfig: {} }), getStyleNameOrDefault: () => 'base' };
            tag.prepareSlideAccess = jest.fn();
            // The rest of the mount handler loads the slides and needs the page; it may stop there.
            try {
                tag.lifecycle.mount.call(tag);
            } catch (error) {
                expect(error).toBeDefined();
            }
            expect(tag.prepareSlideAccess).toHaveBeenCalled();
        });
    });

    describe('toggleAutoplay', () => {
        test('does nothing in a slider that has no slides and so no Swiper', () => {
            const tag = createTag();
            delete tag.swiper;
            const event = {};
            expect(() => tag.toggleAutoplay(event)).not.toThrow();
            expect(event.preventUpdate).toBe(true);
            expect(tag.autoplayPaused).toBe(false);
        });

        test('stops and restarts autoplay, renames the button and skips the riot update', () => {
            const tag = createTag();
            const event = {};

            tag.toggleAutoplay(event);
            expect(event.preventUpdate).toBe(true);
            expect(tag.swiper.autoplay.stop).toHaveBeenCalledTimes(1);
            expect(tag.refs.autoplayToggle.getAttribute('aria-label')).toBe('Play');
            expect(tag.refs.autoplayToggle.classList.contains('-paused')).toBe(true);

            tag.toggleAutoplay({});
            expect(tag.swiper.autoplay.start).toHaveBeenCalledTimes(1);
            expect(tag.refs.autoplayToggle.getAttribute('aria-label')).toBe('Pause');
            expect(tag.refs.autoplayToggle.classList.contains('-paused')).toBe(false);
        });

        test('names the button even when the slider is mounted without the two messages', () => {
            const tag = createTag();
            delete tag.opts.autoplaypausemessage;
            delete tag.opts.autoplayplaymessage;

            tag.toggleAutoplay({});
            expect(tag.refs.autoplayToggle.getAttribute('aria-label')).toBe('Play');
            tag.toggleAutoplay({});
            expect(tag.refs.autoplayToggle.getAttribute('aria-label')).toBe('Pause');
        });

        test('a slider the visitor stopped stays stopped when focus leaves it', () => {
            const tag = createTag();
            tag.toggleAutoplay({});
            tag.resumeAfterFocus({ relatedTarget: document.body });
            expect(tag.swiper.autoplay.start).not.toHaveBeenCalled();
        });
    });

    describe('getA11yMessages', () => {
        const TEXTS = {
            prevslidemessage: 'Previous',
            nextslidemessage: 'Next',
            firstslidemessage: 'First',
            lastslidemessage: 'Last',
            paginationbulletmessage: 'Go to',
        };

        test('hands every text to Swiper under its own name', () => {
            const tag = createTag();
            Object.assign(tag.opts, TEXTS);
            expect(tag.getA11yMessages()).toEqual({
                prevSlideMessage: 'Previous',
                nextSlideMessage: 'Next',
                firstSlideMessage: 'First',
                lastSlideMessage: 'Last',
                paginationBulletMessage: 'Go to {{index}}',
            });
        });

        test('leaves out a text the page does not pass, so Swiper keeps its default', () => {
            const tag = createTag();
            Object.assign(tag.opts, { nextslidemessage: 'Next' });
            expect(tag.getA11yMessages()).toEqual({ nextSlideMessage: 'Next' });
        });

        test('reaches the Swiper configuration of the style', () => {
            const tag = createTag();
            Object.assign(tag.opts, TEXTS);
            const swiperConfig = {};
            tag.amendStyle({ swiperConfig });
            expect(swiperConfig.a11y).toEqual(tag.getA11yMessages());
            expect(swiperConfig.a11y.lastSlideMessage).toBe('Last');
        });
    });

    describe('getLink', () => {
        test.each([
            ['the link of the slide by default', '_self', {}, 'http://example.com/a'],
            ['no link when the link target is none', 'none', {}, ''],
            ['no link when the style turns slide links off', '_self', { linkSlides: false }, ''],
        ])('returns %s', (_, linkTarget, style, expected) => {
            const tag = createTag();
            tag.linkTarget = linkTarget;
            tag.style = Object.assign({ swiperConfig: {} }, style);
            expect(tag.getLink({ link: 'http://example.com/a' })).toBe(expected);
        });
    });

    describe('prefersReducedMotion', () => {
        afterEach(() => {
            delete window.matchMedia;
        });

        test('reads the system setting and is false where matchMedia is missing', () => {
            const tag = createTag();
            expect(tag.prefersReducedMotion()).toBe(false);
            window.matchMedia = jest.fn(() => ({ matches: true }));
            expect(tag.prefersReducedMotion()).toBe(true);
            expect(window.matchMedia).toHaveBeenCalledWith('(prefers-reduced-motion: reduce)');
        });
    });
});
