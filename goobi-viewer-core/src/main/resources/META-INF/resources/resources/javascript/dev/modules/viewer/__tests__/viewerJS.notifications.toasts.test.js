const fs = require('fs');
const path = require('path');

const fired = [];

global.Swal = {
    mixin: () => ({ fire: (params) => fired.push(params) }),
    close: jest.fn(() => fired[fired.length - 1]?.didDestroy()),
    isVisible: () => false,
    stopTimer: () => {},
    resumeTimer: () => {},
};

const initialized = { completeHandlers: [], subscribe: (observer) => initialized.completeHandlers.push(observer.complete) };

global.viewerJS = {
    jsfAjax: { success: { subscribe: () => {} } },
    initialized,
};

(0, eval)(fs.readFileSync(path.join(__dirname, '..', 'viewerJS.notifications.js'), 'utf8'));

const swaltoasts = global.viewerJS.swaltoasts;

const readyTranslator = () => ({
    addTranslations: jest.fn(() => Promise.resolve()),
    translate: (key) => (key === 'overlay__close' ? 'Schließen' : key),
});

const flush = () => new Promise((resolve) => setTimeout(resolve, 0));

const closeCurrent = () => fired[fired.length - 1].didDestroy();

describe('swaltoasts queue', () => {
    beforeEach(() => {
        while (fired.length) {
            closeCurrent();
            fired.length = 0;
        }
        global.Swal.close.mockClear();
        global.viewerJS.translator = readyTranslator();
    });

    afterEach(() => {
        global.Swal.isVisible = () => false;
        jest.useRealTimers();
    });

    test('a success toast closes itself after four seconds', () => {
        swaltoasts.success('Gespeichert');
        expect(fired).toHaveLength(1);
        expect(fired[0].timer).toBe(4000);
        expect(fired[0].showCloseButton).toBe(false);
    });

    test('an error toast stays until it is closed and has a translated close button', async () => {
        swaltoasts.error('Fehler');
        await flush();
        expect(fired).toHaveLength(1);
        expect(fired[0].timer).toBe(0);
        expect(fired[0].showCloseButton).toBe(true);
        expect(fired[0].closeButtonAriaLabel).toBe('Schließen');
    });

    test('toasts are shown one after the other', () => {
        swaltoasts.success('Eins');
        swaltoasts.success('Zwei');
        expect(fired.map((params) => params.title)).toEqual(['Eins']);
        closeCurrent();
        expect(fired.map((params) => params.title)).toEqual(['Eins', 'Zwei']);
    });

    test('a newer message waits until the open error toast is closed', async () => {
        swaltoasts.error('Alter Fehler');
        await flush();
        swaltoasts.success('Neu');
        expect(global.Swal.close).not.toHaveBeenCalled();
        expect(fired.map((params) => params.title)).toEqual(['Alter Fehler']);
        closeCurrent();
        expect(fired.map((params) => params.title)).toEqual(['Alter Fehler', 'Neu']);
    });

    test('Escape closes an open error toast', async () => {
        swaltoasts.error('Fehler');
        await flush();
        expect(swaltoasts.hasPersistentToast()).toBe(true);
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        expect(global.Swal.close).toHaveBeenCalledTimes(1);
        expect(swaltoasts.hasPersistentToast()).toBe(false);
    });

    test('Escape that closed a modal leaves the error toast open', async () => {
        swaltoasts.error('Fehler');
        await flush();
        const closeModal = (event) => event.preventDefault();
        document.body.addEventListener('keydown', closeModal);
        document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
        document.body.removeEventListener('keydown', closeModal);
        document.body.classList.add('modal-open');
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        document.body.classList.remove('modal-open');
        expect(global.Swal.close).not.toHaveBeenCalled();
    });

    test('an error toast appears without a translated label when the translation request hangs', async () => {
        jest.useFakeTimers();
        global.viewerJS.translator = { addTranslations: () => new Promise(() => {}), translate: (key) => key };
        swaltoasts.error('Haengt');
        expect(fired).toHaveLength(0);
        await jest.advanceTimersByTimeAsync(3000);
        expect(fired).toHaveLength(1);
        expect(fired[0].closeButtonAriaLabel).toBeUndefined();
        jest.useRealTimers();
    });

    test('a toast waits while a SweetAlert dialog is open', () => {
        jest.useFakeTimers();
        let dialogOpen = true;
        global.Swal.isVisible = () => dialogOpen;
        swaltoasts.success('Nach dem Dialog');
        expect(fired).toHaveLength(0);
        dialogOpen = false;
        jest.advanceTimersByTime(500);
        expect(fired.map((params) => params.title)).toEqual(['Nach dem Dialog']);
    });

    test('the queue resumes once a dialog that replaced a toast is closed', () => {
        jest.useFakeTimers();
        let dialogOpen = false;
        global.Swal.isVisible = () => dialogOpen;
        swaltoasts.success('Eins');
        swaltoasts.success('Zwei');
        dialogOpen = true;
        closeCurrent();
        expect(fired.map((params) => params.title)).toEqual(['Eins']);
        dialogOpen = false;
        jest.advanceTimersByTime(500);
        expect(fired.map((params) => params.title)).toEqual(['Eins', 'Zwei']);
    });

    test('an error toast still appears when the initialisation never completes', () => {
        jest.useFakeTimers();
        global.viewerJS.translator = function Translator() {};
        swaltoasts.error('Ohne Init');
        expect(fired).toHaveLength(0);
        jest.advanceTimersByTime(3000);
        expect(fired).toHaveLength(1);
        expect(fired[0].closeButtonAriaLabel).toBeUndefined();
        jest.useRealTimers();
    });

    test('an error toast on page load waits until the translator exists', async () => {
        global.viewerJS.translator = function Translator() {};
        swaltoasts.error('Beim Laden');
        await flush();
        expect(fired).toHaveLength(0);

        global.viewerJS.translator = readyTranslator();
        initialized.completeHandlers.forEach((complete) => complete());
        await flush();
        expect(fired).toHaveLength(1);
        expect(fired[0].closeButtonAriaLabel).toBe('Schließen');
    });
});
