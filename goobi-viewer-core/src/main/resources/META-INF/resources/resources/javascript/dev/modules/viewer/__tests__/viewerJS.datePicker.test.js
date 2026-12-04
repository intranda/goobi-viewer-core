// flatpickr stub — datePicker.js checks for its existence
global.flatpickr = function () {
    return { destroy: function () {} };
};

var viewerJS = require('../viewerJS.datePicker.js');
var dp = viewerJS.datePicker;

describe('_toISODate', function () {
    test('formats a normal date', function () {
        expect(dp._toISODate(new Date(2024, 0, 15))).toBe('2024-01-15');
    });

    test('zero-pads single-digit month', function () {
        expect(dp._toISODate(new Date(2024, 2, 5))).toBe('2024-03-05');
    });

    test('handles Dec 31', function () {
        expect(dp._toISODate(new Date(2024, 11, 31))).toBe('2024-12-31');
    });

    test('handles Jan 1', function () {
        expect(dp._toISODate(new Date(2024, 0, 1))).toBe('2024-01-01');
    });

    test('handles historical dates', function () {
        expect(dp._toISODate(new Date(1823, 2, 1))).toBe('1823-03-01');
    });
});

describe('_parseISODate', function () {
    test('parses a normal ISO date', function () {
        var d = dp._parseISODate('2024-03-15');
        expect(d.getFullYear()).toBe(2024);
        expect(d.getMonth()).toBe(2);
        expect(d.getDate()).toBe(15);
    });

    test('parses Jan 1', function () {
        var d = dp._parseISODate('2024-01-01');
        expect(d.getMonth()).toBe(0);
        expect(d.getDate()).toBe(1);
    });

    test('parses historical date', function () {
        var d = dp._parseISODate('1823-06-18');
        expect(d.getFullYear()).toBe(1823);
        expect(d.getMonth()).toBe(5);
        expect(d.getDate()).toBe(18);
    });

    test('is inverse of _toISODate', function () {
        var original = new Date(1893, 2, 1);
        var roundtrip = dp._parseISODate(dp._toISODate(original));
        expect(roundtrip.getFullYear()).toBe(1893);
        expect(roundtrip.getMonth()).toBe(2);
        expect(roundtrip.getDate()).toBe(1);
    });
});

describe('_escapeRegex', function () {
    test('escapes special regex characters', function () {
        expect(dp._escapeRegex('a.b+c')).toBe('a\\.b\\+c');
    });

    test('passes through normal strings', function () {
        expect(dp._escapeRegex('yyyy')).toBe('yyyy');
    });
});

describe('_convertByMap (Java to Flatpickr)', function () {
    test('converts full Java date format', function () {
        expect(dp._convertByMap('dd.MM.yyyy', dp._javaToFp)).toBe('d.m.Y');
    });

    test('converts date+time format', function () {
        expect(dp._convertByMap('dd.MM.yyyy HH:mm', dp._javaToFp)).toBe('d.m.Y H:i');
    });

    test('passes through unknown tokens', function () {
        expect(dp._convertByMap('dd/MM/yyyy', dp._javaToFp)).toBe('d/m/Y');
    });

    test('converts month name format MMMM', function () {
        expect(dp._convertByMap('MMMM yyyy', dp._javaToFp)).toBe('F Y');
    });
});

describe('_convertByMap (Flatpickr to Luxon)', function () {
    test('converts d.m.Y to dd.MM.yyyy', function () {
        expect(dp._convertByMap('d.m.Y', dp._fpToLuxon)).toBe('dd.MM.yyyy');
    });

    test('converts m/d/Y to MM/dd/yyyy', function () {
        expect(dp._convertByMap('m/d/Y', dp._fpToLuxon)).toBe('MM/dd/yyyy');
    });

    test('single-char keys do not collide in single-pass replace', function () {
        expect(dp._convertByMap('H:i', dp._fpToLuxon)).toBe('HH:mm');
    });
});

describe('_resolveLocaleFromConfig', function () {
    test('data-attribute has highest priority', function () {
        var el = { dataset: { datepickerLocale: 'en' } };
        var config = { locale: 'de' };
        var result = dp._resolveLocaleFromConfig(el, config);
        expect(result).toBe(dp.locales.en);
    });

    test('config string is second priority', function () {
        var el = { dataset: {} };
        var config = { locale: 'en' };
        var result = dp._resolveLocaleFromConfig(el, config);
        expect(result).toBe(dp.locales.en);
    });

    test('config object is used directly', function () {
        var customLocale = { dateFormat: 'Y-m-d', firstDay: 0 };
        var el = { dataset: {} };
        var config = { locale: customLocale };
        var result = dp._resolveLocaleFromConfig(el, config);
        expect(result).toBe(customLocale);
    });

    test('falls back to de when nothing provided', function () {
        var el = { dataset: {} };
        var config = {};
        var result = dp._resolveLocaleFromConfig(el, config);
        expect(result).toBe(dp.locales.de);
    });

    test('unknown locale string falls back to en', function () {
        var el = { dataset: {} };
        var config = { locale: 'xx' };
        var result = dp._resolveLocaleFromConfig(el, config);
        expect(result).toBe(dp.locales.en);
    });
});

describe('_wrapCallback', function () {
    test('returns extra when existing is null', function () {
        var extra = function () {};
        expect(dp._wrapCallback(null, extra)).toBe(extra);
    });

    test('returns extra when existing is undefined', function () {
        var extra = function () {};
        expect(dp._wrapCallback(undefined, extra)).toBe(extra);
    });

    test('calls both functions in order', function () {
        var calls = [];
        var existing = function () {
            calls.push('existing');
        };
        var extra = function () {
            calls.push('extra');
        };
        var wrapped = dp._wrapCallback(existing, extra);
        wrapped();
        expect(calls).toEqual(['existing', 'extra']);
    });

    test('passes arguments to both functions', function () {
        var existingArgs, extraArgs;
        var existing = function (a, b) {
            existingArgs = [a, b];
        };
        var extra = function (a, b) {
            extraArgs = [a, b];
        };
        var wrapped = dp._wrapCallback(existing, extra);
        wrapped('foo', 'bar');
        expect(existingArgs).toEqual(['foo', 'bar']);
        expect(extraArgs).toEqual(['foo', 'bar']);
    });

    test('handles array of functions (flatpickr convention)', function () {
        var fn1 = function () {};
        var fn2 = function () {};
        var extra = function () {};
        var result = dp._wrapCallback([fn1, fn2], extra);
        expect(Array.isArray(result)).toBe(true);
        expect(result).toEqual([fn1, fn2, extra]);
    });
});

describe('_enableInlineKeyboard', () => {
    const cells = [
        ['prev', '-has-data- prevMonthDay'],
        ['1', ''],
        ['2', '-has-data-'],
        ['3', ''],
        ['4', ''],
        ['5', '-has-data- -current-issue-'],
        ['6', ''],
        ['7', ''],
        ['8', ''],
        ['9', '-has-data- -has-multiple-'],
        ['10', ''],
        ['11', ''],
        ['12', '-has-data-'],
        ['next', '-has-data- nextMonthDay'],
    ];

    let calendar;
    let calendarKeys;

    function buildCalendar({ withCurrentIssue = true } = {}) {
        const days = cells
            .map(([label, cls]) => (withCurrentIssue ? [label, cls] : [label, cls.replace('-current-issue-', '')]))
            .map(([label, cls]) => `<span class="flatpickr-day ${cls}" tabindex="-1" data-day="${label}">${label}</span>`)
            .join('');
        document.body.innerHTML = `
            <div class="flatpickr-calendar">
                <div class="flatpickr-months">
                    <span class="flatpickr-prev-month"></span>
                    <select class="flatpickr-monthDropdown-months"><option>Jan</option></select>
                    <input class="cur-year">
                    <span class="flatpickr-next-month"></span>
                </div>
                <div class="flatpickr-days"><div class="dayContainer">${days}</div></div>
            </div>`;
        calendar = document.querySelector('.flatpickr-calendar');
        calendarKeys = [];
        calendar.addEventListener('keydown', (event) => calendarKeys.push(event.key));
        return calendar;
    }

    const day = (label) => calendar.querySelector(`[data-day="${label}"]`);
    const focused = () => document.activeElement.dataset.day;

    function press(target, key, init = {}) {
        const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
        target.dispatchEvent(event);
        return event;
    }

    test('turns the data days of the shown month into buttons and makes the current issue the tab stop', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        expect(['2', '5', '9', '12'].map((label) => day(label).getAttribute('role'))).toEqual(['button', 'button', 'button', 'button']);
        expect(day('prev').hasAttribute('role')).toBe(false);
        expect(day('next').hasAttribute('role')).toBe(false);
        expect(day('5').getAttribute('aria-current')).toBe('page');
        expect(day('9').getAttribute('aria-haspopup')).toBe('menu');
        expect(calendar.querySelectorAll('.flatpickr-day[tabindex="0"]')).toHaveLength(1);
        expect(day('5').getAttribute('tabindex')).toBe('0');
    });

    test('falls back to the first data day as tab stop without a current issue', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar({ withCurrentIssue: false }) });
        expect(day('2').getAttribute('tabindex')).toBe('0');
        expect(day('prev').getAttribute('tabindex')).toBe('-1');
    });

    test('gives the header controls names, falling back to English ones', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() }, { prevMonth: 'Vorheriger Monat' });
        const prev = calendar.querySelector('.flatpickr-prev-month');
        expect(prev.getAttribute('role')).toBe('button');
        expect(prev.getAttribute('tabindex')).toBe('0');
        expect(prev.getAttribute('aria-label')).toBe('Vorheriger Monat');
        expect(calendar.querySelector('.flatpickr-next-month').getAttribute('aria-label')).toBe('Next month');
        expect(calendar.querySelector('.flatpickr-monthDropdown-months').getAttribute('aria-label')).toBe('Month');
        expect(calendar.querySelector('.cur-year').getAttribute('aria-label')).toBe('Year');
    });

    test('Enter on a month arrow clicks it once and keeps the key away from flatpickr', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        const next = calendar.querySelector('.flatpickr-next-month');
        const click = jest.fn();
        next.addEventListener('click', click);
        const event = press(next, 'Enter');
        press(next, ' ');
        expect(click).toHaveBeenCalledTimes(2);
        expect(event.defaultPrevented).toBe(true);
        expect(calendarKeys).toEqual([]);
    });

    test('a disabled month arrow ignores Enter and Space', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        const prev = calendar.querySelector('.flatpickr-prev-month');
        prev.setAttribute('aria-disabled', 'true');
        const click = jest.fn();
        prev.addEventListener('click', click);
        expect(press(prev, 'Enter').defaultPrevented).toBe(true);
        expect(press(prev, ' ').defaultPrevented).toBe(true);
        expect(click).not.toHaveBeenCalled();
    });

    test('arrow keys, Home and End move the focus between the data days of the shown month', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        day('5').focus();
        const steps = ['ArrowRight', 'ArrowRight', 'ArrowRight', 'Home', 'ArrowLeft', 'ArrowDown', 'ArrowDown', 'ArrowUp', 'End'].map((key) => {
            press(document.activeElement, key);
            return focused();
        });
        expect(steps).toEqual(['9', '12', '12', '2', '2', '9', '9', '2', '12']);
        expect(day('12').getAttribute('tabindex')).toBe('0');
        expect(day('5').getAttribute('tabindex')).toBe('-1');
    });

    test('the days keep moving keys and Shift+Tab away from flatpickr, other keys pass', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        day('5').focus();
        expect(press(day('5'), 'ArrowRight').defaultPrevented).toBe(true);
        expect(press(day('9'), 'Tab', { shiftKey: true }).defaultPrevented).toBe(false);
        press(day('9'), 'Tab');
        press(day('9'), 'Enter');
        expect(calendarKeys).toEqual(['Tab', 'Enter']);
    });

    test('key combinations with Alt, Ctrl or Cmd keep their browser function', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        day('5').focus();
        expect(press(day('5'), 'ArrowLeft', { altKey: true }).defaultPrevented).toBe(false);
        expect(press(day('5'), 'Home', { metaKey: true }).defaultPrevented).toBe(false);
        expect(focused()).toBe('5');
        expect(calendarKeys).toEqual([]);
    });

    test('a data day that gets the focus becomes the tab stop', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        day('9').focus();
        expect(day('9').getAttribute('tabindex')).toBe('0');
        expect(day('5').getAttribute('tabindex')).toBe('-1');
    });

    test('the month select keeps its arrow keys, the year input only left and right', () => {
        dp._enableInlineKeyboard({ calendarContainer: buildCalendar() });
        press(calendar.querySelector('.flatpickr-monthDropdown-months'), 'ArrowDown');
        press(calendar.querySelector('.cur-year'), 'ArrowLeft');
        press(calendar.querySelector('.cur-year'), 'ArrowUp');
        expect(calendarKeys).toEqual(['ArrowUp']);
    });
});

describe('createInlineCalendar with flatpickr', () => {
    const flatpickrStub = global.flatpickr;

    beforeAll(() => {
        global.flatpickr = require('../../../../libs/flatpickr/flatpickr.js');
    });

    afterAll(() => {
        global.flatpickr = flatpickrStub;
    });

    test('keeps the day buttons and the tab stop when a selection rebuilds the days', () => {
        document.body.innerHTML = '<div id="calendar"></div>';
        const onDayClick = jest.fn();
        const fp = dp.createInlineCalendar(document.getElementById('calendar'), {
            hasDataDates: ['1920-03-05', '1920-03-09'],
            hasMultipleMap: { '1920-03-09': [{}, {}] },
            currentIssueDate: '1920-03-05',
            defaultDate: new Date(1920, 2, 1),
            onDayClick,
        });
        const dataDay = (label) =>
            [...fp.calendarContainer.querySelectorAll('.flatpickr-day.-has-data-')].find((d) => d.textContent === label && !d.matches('.prevMonthDay, .nextMonthDay'));
        const before = dataDay('9');
        before.focus();
        before.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', keyCode: 13, bubbles: true, cancelable: true }));
        const after = dataDay('9');
        expect(after).not.toBe(before);
        expect(onDayClick).toHaveBeenCalledWith('1920-03-09', expect.any(Date), after);
        expect(after.getAttribute('role')).toBe('button');
        expect(after.getAttribute('aria-haspopup')).toBe('menu');
        expect(after.getAttribute('tabindex')).toBe('0');
        expect(dataDay('5').getAttribute('aria-current')).toBe('page');
        expect(fp.calendarContainer.querySelectorAll('.flatpickr-day[tabindex="0"]')).toHaveLength(1);
    });
});
