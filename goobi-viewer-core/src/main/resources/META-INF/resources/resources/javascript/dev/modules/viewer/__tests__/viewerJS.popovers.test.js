/**
 * Unit tests for viewerJS.popovers.findTip: the popover a trigger has opened.
 */
const viewerJS = require('../viewerJS.popovers.js');

describe('viewerJS.popovers click-outside handler', () => {
    const realPopover = $.fn.popover;

    beforeEach(() => {
        $.fn.popover = jest.fn(function () {
            return this;
        });
        document.body.innerHTML = `
            <button id="trigger" data-popover-element="#content" data-popover-dismiss="click-outside" data-a11y-bound="true"></button>
            <div id="content"></div>`;
        viewerJS.popovers.init();
    });

    afterEach(() => {
        $.fn.popover = realPopover;
        $('body').off('click.popover');
    });

    test('a popover closed without a click outside, e.g. by Escape, opens again on the next click', () => {
        const $trigger = $('#trigger');
        $trigger.trigger('shown.bs.popover');
        $trigger.trigger('hidden.bs.popover');
        $.fn.popover.mockClear();
        $trigger.trigger('click');
        expect($.fn.popover.mock.calls.map((call) => call[0])).toEqual(['toggle']);
    });

    test('a click outside still closes the open popover', () => {
        const $trigger = $('#trigger');
        $trigger.trigger('shown.bs.popover');
        $.fn.popover.mockClear();
        $('body').trigger('click');
        expect($.fn.popover).toHaveBeenCalledWith('hide');
    });
});

describe('viewerJS.popovers.findTip', () => {
    let trigger;
    let fallback;

    beforeEach(() => {
        document.body.innerHTML = `
            <button id="trigger"></button>
            <div id="popover7"></div>
            <div id="null" class="ugcBox"></div>
            <div id="fallback"></div>`;
        trigger = document.getElementById('trigger');
        fallback = document.getElementById('fallback');
    });

    test('returns the popover the trigger points to', () => {
        trigger.setAttribute('aria-describedby', 'popover7');
        expect(viewerJS.popovers.findTip(trigger, fallback).id).toBe('popover7');
    });

    test('a trigger without aria-describedby gets the popover of Bootstrap, not an element with the id "null"', () => {
        expect(viewerJS.popovers.findTip(trigger, fallback)).toBe(fallback);
    });

    test('an outdated aria-describedby falls back as well', () => {
        trigger.setAttribute('aria-describedby', 'gone');
        expect(viewerJS.popovers.findTip(trigger, fallback)).toBe(fallback);
    });

    test('returns null when nothing is open', () => {
        expect(viewerJS.popovers.findTip(trigger)).toBeNull();
    });
});
