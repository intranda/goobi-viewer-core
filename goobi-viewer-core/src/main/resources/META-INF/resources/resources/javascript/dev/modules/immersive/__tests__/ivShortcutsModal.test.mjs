/**
 * Unit tests for the shortcuts help modal: '?'/Escape through the dispatcher,
 * open guards (typing targets, other overlays), and the focus-restore
 * regression (a '?'-opened dialog must return focus to the rail trigger, not
 * leave it on <body>).
 */
import { jest } from '@jest/globals';
import { setupShortcutsModal } from '../ui/ivShortcutsModal.mjs';
import { createKeyDispatcher } from '../shared/ivKeys.mjs';

function mountMarkup(storage) {
    document.body.innerHTML = `
        <button data-immersive-shortcuts-trigger aria-expanded="false"></button>
        <div id="immersiveShortcuts" hidden>
            <div class="immersive__shortcuts-dialog">
                <button class="immersive__shortcuts-close"></button>
                <input type="checkbox" data-immersive-shortcuts-char-keys checked />
            </div>
        </div>
        <input id="someInput" type="text" />`;
    const keys = createKeyDispatcher();
    const closePanels = jest.fn();
    const modal = setupShortcutsModal(closePanels, keys, storage);
    return {
        modal,
        charKeysToggle: document.querySelector('[data-immersive-shortcuts-char-keys]'),
        keys,
        closePanels,
        overlay: document.getElementById('immersiveShortcuts'),
        trigger: document.querySelector('[data-immersive-shortcuts-trigger]'),
        closeBtn: document.querySelector('.immersive__shortcuts-close'),
        input: document.getElementById('someInput'),
    };
}

const question = (target) => ({ key: '?', ctrlKey: false, metaKey: false, altKey: false, target: target || document.body, preventDefault: jest.fn() });

describe('setupShortcutsModal', () => {
    afterEach(() => {
        document.body.innerHTML = '';
    });

    test("'?' opens the modal and focuses the close button", () => {
        const { keys, overlay, trigger, closeBtn } = mountMarkup();
        expect(keys.handleEvent(question())).toBe(true);
        expect(overlay.hidden).toBe(false);
        expect(trigger.getAttribute('aria-expanded')).toBe('true');
        expect(document.activeElement).toBe(closeBtn);
    });

    test("'?' inside a typing target does not open the modal", () => {
        const { keys, overlay, input } = mountMarkup();
        expect(keys.handleEvent(question(input))).toBe(false);
        expect(overlay.hidden).toBe(true);
    });

    test("'?' while another immersive overlay is open does not open the modal", () => {
        const { keys, overlay } = mountMarkup();
        const panel = document.createElement('aside');
        panel.className = 'immersive__panel-left is-open';
        document.body.appendChild(panel);
        expect(keys.handleEvent(question())).toBe(false);
        expect(overlay.hidden).toBe(true);
    });

    test("Escape closes a '?'-opened modal and restores focus to the trigger (body-opener regression)", () => {
        const { keys, overlay, trigger } = mountMarkup();
        keys.handleEvent(question()); // opener is <body>
        expect(keys.handleEvent({ key: 'Escape' })).toBe(true);
        expect(overlay.hidden).toBe(true);
        expect(trigger.getAttribute('aria-expanded')).toBe('false');
        expect(document.activeElement).toBe(trigger);
    });

    test('the rail trigger toggles the modal and closes open panels first', () => {
        const { overlay, trigger, closePanels } = mountMarkup();
        trigger.click();
        expect(closePanels).toHaveBeenCalledTimes(1);
        expect(overlay.hidden).toBe(false);
        trigger.click();
        expect(overlay.hidden).toBe(true);
    });

    test('a click on the scrim closes; a click inside the dialog does not', () => {
        const { overlay, trigger } = mountMarkup();
        trigger.click();
        overlay.querySelector('.immersive__shortcuts-dialog').dispatchEvent(new MouseEvent('click', { bubbles: true }));
        expect(overlay.hidden).toBe(false);
        overlay.dispatchEvent(new MouseEvent('click', { bubbles: true }));
        expect(overlay.hidden).toBe(true);
    });

    test("with single-character shortcuts turned off, '?' no longer opens the modal but the switch shows the state", () => {
        const data = { 'goobi.viewer.immersive.charKeys': 'off' };
        const storage = { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => (data[k] = v) };
        const { keys, overlay, charKeysToggle, trigger } = mountMarkup(storage);

        expect(charKeysToggle.checked).toBe(false);
        expect(trigger.hasAttribute('data-char-keys-off')).toBe(true);
        expect(keys.handleEvent(question())).toBe(false);
        expect(overlay.hidden).toBe(true);

        charKeysToggle.checked = true;
        charKeysToggle.dispatchEvent(new Event('change'));
        expect(data['goobi.viewer.immersive.charKeys']).toBe('on');
        expect(trigger.hasAttribute('data-char-keys-off')).toBe(false);
        expect(keys.handleEvent(question())).toBe(true);
    });

    test('follows a change made in another tab, and checks again when the dialog opens', () => {
        const data = {};
        const storage = { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => (data[k] = v) };
        const { charKeysToggle, trigger } = mountMarkup(storage);

        data['goobi.viewer.immersive.charKeys'] = 'off';
        window.dispatchEvent(new Event('storage'));
        expect(charKeysToggle.checked).toBe(false);
        expect(trigger.hasAttribute('data-char-keys-off')).toBe(true);

        data['goobi.viewer.immersive.charKeys'] = 'on';
        trigger.click();
        expect(charKeysToggle.checked).toBe(true);
        expect(trigger.hasAttribute('data-char-keys-off')).toBe(false);
    });

    test('closing hands the focus to the first rail button when the trigger cannot take it', () => {
        const data = {};
        const storage = { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => (data[k] = v) };
        const { trigger, closeBtn } = mountMarkup(storage);
        const first = document.createElement('button');
        first.className = 'immersive__tool-btn';
        document.body.prepend(first);
        trigger.click();
        trigger.focus = () => {};
        closeBtn.click();
        expect(document.activeElement).toBe(first);
    });

    test('the rail trigger is not marked while the single-character shortcuts are on', () => {
        const data = {};
        const storage = { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => (data[k] = v) };
        const { charKeysToggle, trigger } = mountMarkup(storage);
        expect(trigger.hasAttribute('data-char-keys-off')).toBe(false);

        charKeysToggle.checked = false;
        charKeysToggle.dispatchEvent(new Event('change'));
        expect(trigger.hasAttribute('data-char-keys-off')).toBe(true);
    });
});

describe('setupShortcutsModal teardown', () => {
    test('destroy detaches the trigger and the dispatcher handler', () => {
        const { modal, keys, overlay, trigger } = mountMarkup();
        modal.destroy();
        trigger.click();
        expect(overlay.hidden).toBe(true);
        expect(keys.handleEvent(question())).toBe(false);
    });

    test('destroy also stops following the single-character switch', () => {
        const data = {};
        const storage = { getItem: (k) => (k in data ? data[k] : null), setItem: (k, v) => (data[k] = v) };
        const { modal, trigger } = mountMarkup(storage);
        modal.destroy();
        data['goobi.viewer.immersive.charKeys'] = 'off';
        window.dispatchEvent(new Event('storage'));
        expect(trigger.hasAttribute('data-char-keys-off')).toBe(false);
    });
});
