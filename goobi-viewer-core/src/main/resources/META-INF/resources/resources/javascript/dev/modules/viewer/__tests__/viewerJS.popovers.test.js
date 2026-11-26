/**
 * Unit tests for viewerJS.popovers.findTip: the popover a trigger has opened.
 */
const viewerJS = require('../viewerJS.popovers.js');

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
