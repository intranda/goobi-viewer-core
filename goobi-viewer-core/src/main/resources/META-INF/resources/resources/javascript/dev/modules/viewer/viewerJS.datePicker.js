/**
 * This file is part of the Goobi viewer - a content presentation and management
 * application for digitized objects.
 *
 * Visit these websites for more information. - http://www.intranda.com -
 * http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under the terms
 * of the GNU General Public License as published by the Free Software Foundation; either
 * version 2 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with this
 * program. If not, see <http://www.gnu.org/licenses/>.
 *
 * @module viewerJS.datePicker
 * @description Flatpickr wrapper for the Goobi viewer. Provides date pickers,
 * date range pickers, and inline calendars with locale support,
 * format conversion, and auto-initialization from data-attributes.
 */
var viewerJS = (function (viewer) {
    'use strict';

    // -- Private helpers ------------------------------------------------------

    function _toISODate(d) {
        return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
    }

    function _parseISODate(isoStr) {
        var parts = isoStr.split('-');
        return new Date(parseInt(parts[0], 10), parseInt(parts[1], 10) - 1, parseInt(parts[2], 10));
    }

    var _javaToFp = { yyyy: 'Y', MMMM: 'F', MM: 'm', dd: 'd', HH: 'H', hh: 'h', mm: 'i', aa: 'K' };
    var _fpToLuxon = { Y: 'yyyy', F: 'MMMM', m: 'MM', d: 'dd', H: 'HH', h: 'hh', i: 'mm', K: 'aa' };

    function _escapeRegex(s) {
        return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    }

    function _convertByMap(format, map) {
        if (!format) return format;
        var tokens = Object.keys(map).sort(function (a, b) {
            return b.length - a.length;
        });
        var regex = new RegExp(tokens.map(_escapeRegex).join('|'), 'g');
        return format.replace(regex, function (match) {
            return map[match];
        });
    }

    function _hideExtraWeekRow(fp) {
        var dc = fp.days;
        if (!dc) return;
        var cells = dc.querySelectorAll('.flatpickr-day');
        if (cells.length < 42) return;
        var allNextMonth = true;
        for (var i = 35; i < 42; i++) {
            if (!cells[i].classList.contains('nextMonthDay')) {
                allNextMonth = false;
                break;
            }
        }
        dc.classList.toggle('--hide-last-row', allNextMonth);
    }

    const _otherMonth = ':not(.prevMonthDay):not(.nextMonthDay)';

    /**
     * @param {Element} el element to test
     * @returns {boolean} true for a day of the shown month that has data and can be opened
     */
    function _isDataDay(el) {
        return Boolean(el?.matches?.(`.flatpickr-day.-has-data-${_otherMonth}`));
    }

    function _dataDays(container) {
        return [...container.querySelectorAll(`.flatpickr-day.-has-data-${_otherMonth}`)];
    }

    /**
     * Makes the given day the one day of the calendar that the Tab key reaches.
     *
     * @param {Element} container calendar container of the flatpickr instance
     * @param {Element} day day element that becomes the tab stop
     */
    function _setDayTabStop(container, day) {
        container.querySelectorAll('.flatpickr-day').forEach((d) => d.setAttribute('tabindex', d === day ? '0' : '-1'));
    }

    /**
     * Turns the days with data of the shown month into buttons and picks the tab stop: the current issue, otherwise the first day with
     * data. Runs again after every month change, because flatpickr renders the days anew.
     *
     * @param {Object} fp flatpickr instance of an inline calendar
     */
    function _updateDayFocus(fp) {
        const container = fp.calendarContainer;
        const days = _dataDays(container);
        days.forEach((day) => {
            day.setAttribute('role', 'button');
            if (day.classList.contains('-has-multiple-')) {
                day.setAttribute('aria-haspopup', 'menu');
            }
            if (day.classList.contains('-current-issue-')) {
                day.setAttribute('aria-current', 'page');
            }
        });
        const stop = container.querySelector(`.flatpickr-day.-current-issue-.-has-data-${_otherMonth}`) || days[0];
        if (stop) {
            _setDayTabStop(container, stop);
        }
    }

    /**
     * Finds the day with data the focus moves to: left and right go to the previous or next one, up and down to the nearest one in the
     * same weekday column, Home and End to the first or last one of the month.
     *
     * @param {Element} container calendar container of the flatpickr instance
     * @param {Element} day day that has the focus
     * @param {string} key key of the keydown event
     * @returns {Element|undefined|null} the target day, undefined if there is none in that direction, null for a key the days ignore
     */
    function _findDayTarget(container, day, key) {
        const days = _dataDays(container);
        const index = days.indexOf(day);
        const jumps = { ArrowLeft: days[index - 1], ArrowRight: days[index + 1], Home: days[0], End: days[days.length - 1] };
        if (key in jumps) {
            return jumps[key];
        }
        if (key !== 'ArrowUp' && key !== 'ArrowDown') {
            return null;
        }
        const all = [...container.querySelectorAll('.flatpickr-day')];
        const step = key === 'ArrowUp' ? -7 : 7;
        for (let i = all.indexOf(day) + step; i >= 0 && i < all.length; i += step) {
            if (_isDataDay(all[i])) {
                return all[i];
            }
        }
        return undefined;
    }

    /**
     * Moves the keyboard focus between the days with data.
     *
     * @param {Element} container calendar container of the flatpickr instance
     * @param {KeyboardEvent} event keydown event from inside the days
     */
    function _moveDayFocus(container, event) {
        if (!_isDataDay(event.target)) {
            return;
        }
        if (event.key === 'Tab') {
            if (event.shiftKey) {
                event.stopPropagation();
            }
            return;
        }
        if (event.altKey || event.ctrlKey || event.metaKey) {
            event.stopPropagation();
            return;
        }
        const target = _findDayTarget(container, event.target, event.key);
        if (target === null) {
            return;
        }
        event.preventDefault();
        event.stopPropagation();
        if (target) {
            _setDayTabStop(container, target);
            target.focus();
        }
    }

    /**
     * Keeps flatpickr's calendar key handling away from a header control, so the listed keys act natively.
     *
     * @param {Element|null} control month select or year input
     * @param {string[]} keys keys the control handles itself
     */
    function _keepNativeKeys(control, keys) {
        control?.addEventListener('keydown', (event) => {
            if (keys.includes(event.key)) {
                event.stopPropagation();
            }
        });
    }

    function _wrapCallback(existing, extra) {
        if (!existing) return extra;
        if (Array.isArray(existing)) return existing.concat(extra);
        return function () {
            existing.apply(this, arguments);
            extra.apply(this, arguments);
        };
    }

    // -- Public API -----------------------------------------------------------

    viewer.datePicker = {
        // Test-accessible helpers
        _toISODate: _toISODate,
        _parseISODate: _parseISODate,
        _escapeRegex: _escapeRegex,
        _convertByMap: _convertByMap,
        _wrapCallback: _wrapCallback,
        _updateDayFocus,
        _javaToFp: _javaToFp,
        _fpToLuxon: _fpToLuxon,

        instances: [],

        // -- Locales ----------------------------------------------------------

        locales: {
            de: {
                days: ['Sonntag', 'Montag', 'Dienstag', 'Mittwoch', 'Donnerstag', 'Freitag', 'Samstag'],
                daysShort: ['Son', 'Mon', 'Die', 'Mit', 'Don', 'Fre', 'Sam'],
                daysMin: ['So', 'Mo', 'Di', 'Mi', 'Do', 'Fr', 'Sa'],
                months: ['Januar', 'Februar', 'März', 'April', 'Mai', 'Juni', 'Juli', 'August', 'September', 'Oktober', 'November', 'Dezember'],
                monthsShort: ['Jan', 'Feb', 'Mär', 'Apr', 'Mai', 'Jun', 'Jul', 'Aug', 'Sep', 'Okt', 'Nov', 'Dez'],
                today: 'Heute',
                clear: 'Löschen',
                dateFormat: 'd.m.Y',
                timeFormat: 'H:i',
                firstDay: 1,
            },
            en: {
                days: ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'],
                daysShort: ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'],
                daysMin: ['Su', 'Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa'],
                months: ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'],
                monthsShort: ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'],
                today: 'Today',
                clear: 'Clear',
                dateFormat: 'm/d/Y',
                timeFormat: 'h:i K',
                firstDay: 0,
            },
        },

        // -- Defaults ---------------------------------------------------------

        defaults: {
            closeOnSelect: true,
            clickOpens: true,
            disableMobile: true,
            allowInput: true,
            navTitles: {
                days: 'MMMM yyyy',
                months: 'yyyy',
                years: 'yyyy1 - yyyy2',
            },
            prevArrow:
                '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2"><polyline points="15 18 9 12 15 6"/></svg>',
            nextArrow:
                '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2"><polyline points="9 18 15 12 9 6"/></svg>',
        },

        // -- Locale resolution ------------------------------------------------

        _toFlatpickrLocale: function (localeObj) {
            if (!localeObj) return {};
            return {
                weekdays: {
                    shorthand: localeObj.daysMin || localeObj.daysShort || [],
                    longhand: localeObj.days || [],
                },
                months: {
                    shorthand: localeObj.monthsShort || [],
                    longhand: localeObj.months || [],
                },
                firstDayOfWeek: typeof localeObj.firstDay === 'number' ? localeObj.firstDay : 1,
            };
        },

        _resolveLocale: function (localeStr) {
            if (!localeStr) localeStr = 'de';
            var key = localeStr.toLowerCase().substring(0, 2);
            return this.locales[key] || this.locales['en'];
        },

        _resolveLocaleFromConfig: function (el, config) {
            var key = (el.dataset && el.dataset.datepickerLocale) || null;
            if (key) return this._resolveLocale(key);
            if (typeof config.locale === 'string') return this._resolveLocale(config.locale);
            if (config.locale && typeof config.locale === 'object') return config.locale;
            return this._resolveLocale('de');
        },

        // -- Date parsing -----------------------------------------------------

        _parseExistingDate: function (value, formatObj) {
            if (!value || !formatObj || !formatObj.dateFormat) return null;
            if (typeof luxon === 'undefined') return null;
            var dt = luxon.DateTime.fromFormat(value.trim(), formatObj.dateFormat);
            return dt.isValid ? dt.toJSDate() : null;
        },

        // -- Factory methods --------------------------------------------------

        create: function (el, opts) {
            if (!el || typeof flatpickr === 'undefined') {
                console.warn('viewerJS.datePicker: flatpickr not loaded or element missing');
                return null;
            }

            var config = Object.assign({}, this.defaults, opts);

            var resolvedLocale = this._resolveLocaleFromConfig(el, config);
            config.locale = resolvedLocale;

            var javaFormat = null;
            var formatAttr = el.getAttribute('data-format');
            if (formatAttr) {
                javaFormat = formatAttr;
            } else if (el.dataset && el.dataset.datepickerFormat) {
                javaFormat = el.dataset.datepickerFormat;
            }

            if (javaFormat) {
                config.dateFormat = _convertByMap(javaFormat, _javaToFp);
            }
            if (el.dataset && el.dataset.datepickerMin) {
                config.minDate = el.dataset.datepickerMin;
            }
            if (el.dataset && el.dataset.datepickerMax) {
                config.maxDate = el.dataset.datepickerMax;
            }
            if (el.dataset && el.dataset.datepickerMode === 'range') {
                config.mode = 'range';
            }
            if (el.dataset && el.dataset.datepickerInline === 'true') {
                config.inline = true;
            }

            if (el.tagName === 'INPUT' && el.value && !config.defaultDate && !config.selectedDates) {
                var parseFmt = javaFormat || (resolvedLocale && resolvedLocale.dateFormat ? _convertByMap(resolvedLocale.dateFormat, _fpToLuxon) : null);
                if (parseFmt) {
                    var existingDate = this._parseExistingDate(el.value, { dateFormat: parseFmt });
                    if (existingDate) {
                        config.defaultDate = [existingDate];
                    }
                }
            }

            var isBuiltinLocale = resolvedLocale === this.locales.de || resolvedLocale === this.locales.en;

            var fpLocale;
            if (isBuiltinLocale) {
                fpLocale = Object.assign({}, this._toFlatpickrLocale(resolvedLocale), {
                    dateFormat: resolvedLocale.dateFormat,
                });
            } else {
                fpLocale = resolvedLocale || {};
            }

            var fpConfig = {
                closeOnSelect: config.closeOnSelect !== undefined ? config.closeOnSelect : true,
                clickOpens: config.clickOpens !== undefined ? config.clickOpens : true,
                disableMobile: config.disableMobile !== undefined ? config.disableMobile : true,
                allowInput: config.allowInput !== undefined ? config.allowInput : true,
                locale: fpLocale,
            };

            fpConfig.dateFormat = config.dateFormat || (resolvedLocale && resolvedLocale.dateFormat) || 'Y-m-d';

            var _fpPassthrough = [
                'minDate',
                'maxDate',
                'mode',
                'inline',
                'defaultDate',
                'onChange',
                'onDayCreate',
                'onReady',
                'onYearChange',
                'onMonthChange',
                'prevArrow',
                'nextArrow',
                'navTitles',
            ];

            _fpPassthrough.forEach(function (key) {
                if (config[key] !== undefined) fpConfig[key] = config[key];
            });

            // Hide empty 6th week row on all calendars
            var hideRow = function (selectedDates, dateStr, fp) {
                _hideExtraWeekRow(fp);
            };
            fpConfig.onReady = _wrapCallback(fpConfig.onReady, hideRow);
            fpConfig.onOpen = _wrapCallback(fpConfig.onOpen, hideRow);
            fpConfig.onChange = _wrapCallback(fpConfig.onChange, hideRow);
            fpConfig.onMonthChange = _wrapCallback(fpConfig.onMonthChange, hideRow);
            fpConfig.onYearChange = _wrapCallback(fpConfig.onYearChange, hideRow);

            var instance = flatpickr(el, fpConfig);

            // Observe DOM changes to reliably hide the 6th week row
            if (instance.days && typeof MutationObserver !== 'undefined') {
                var _updating = false;
                var observer = new MutationObserver(function () {
                    if (_updating) return;
                    _updating = true;
                    _hideExtraWeekRow(instance);
                    _updating = false;
                });
                observer.observe(instance.days, { childList: true, subtree: true });
                var origDestroy = instance.destroy;
                instance.destroy = function () {
                    observer.disconnect();
                    origDestroy.call(instance);
                };
            }

            this.instances.push(instance);
            return instance;
        },

        createRange: function (startEl, endEl, opts) {
            var baseOpts = Object.assign({}, this.defaults, opts);
            var _updating = false;
            var externalOnChange = opts && opts.onChange ? opts.onChange : null;

            var endInstance;
            var startOpts = Object.assign({}, baseOpts);
            startOpts.onChange = function (selectedDates, dateStr, instance) {
                if (_updating) return;
                var date = selectedDates && selectedDates.length && selectedDates[0] ? selectedDates[0] : null;
                if (date && endInstance) {
                    _updating = true;
                    endInstance.set('minDate', date);
                    _updating = false;
                }
                if (externalOnChange) {
                    externalOnChange(selectedDates, dateStr, instance);
                }
            };

            var startInstance = this.create(startEl, startOpts);

            var endOpts = Object.assign({}, baseOpts);
            endOpts.onChange = function (selectedDates, dateStr, instance) {
                if (_updating) return;
                var date = selectedDates && selectedDates.length && selectedDates[0] ? selectedDates[0] : null;
                if (date && startInstance) {
                    _updating = true;
                    startInstance.set('maxDate', date);
                    _updating = false;
                }
                if (externalOnChange) {
                    externalOnChange(selectedDates, dateStr, instance);
                }
            };

            endInstance = this.create(endEl, endOpts);

            if (startInstance && startInstance.selectedDates && startInstance.selectedDates.length && endInstance) {
                endInstance.set('minDate', startInstance.selectedDates[0]);
            }
            if (endInstance && endInstance.selectedDates && endInstance.selectedDates.length && startInstance) {
                startInstance.set('maxDate', endInstance.selectedDates[0]);
            }

            return { start: startInstance, end: endInstance };
        },

        /**
         * Makes an inline calendar usable with the keyboard: the month arrows become named buttons, the month selection joins the tab
         * order, and the days with data form one tab stop that the arrow keys move along. Enter or Space opens a day through the global
         * key handler for role="button".
         *
         * @param {Object} fp flatpickr instance of an inline calendar
         * @param {Object} [labels] names for prevMonth, nextMonth, month and year
         */
        _enableInlineKeyboard(fp, labels) {
            const names = { prevMonth: 'Previous month', nextMonth: 'Next month', month: 'Month', year: 'Year', ...labels };
            const container = fp.calendarContainer;
            [
                ['.flatpickr-prev-month', names.prevMonth],
                ['.flatpickr-next-month', names.nextMonth],
            ].forEach(([selector, name]) => {
                const arrow = container.querySelector(selector);
                if (!arrow) {
                    return;
                }
                arrow.setAttribute('role', 'button');
                arrow.setAttribute('tabindex', '0');
                arrow.setAttribute('aria-label', name);
                arrow.addEventListener('keydown', (event) => {
                    if (event.key !== 'Enter' && event.key !== ' ') {
                        return;
                    }
                    event.preventDefault();
                    event.stopPropagation();
                    if (arrow.getAttribute('aria-disabled') !== 'true') {
                        arrow.click();
                    }
                });
            });
            const month = container.querySelector('.flatpickr-monthDropdown-months');
            if (month) {
                month.setAttribute('tabindex', '0');
                month.setAttribute('aria-label', names.month);
                _keepNativeKeys(month, ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Enter']);
            }
            const year = container.querySelector('.cur-year');
            year?.setAttribute('aria-label', names.year);
            _keepNativeKeys(year, ['ArrowLeft', 'ArrowRight']);
            const days = container.querySelector('.flatpickr-days');
            if (days) {
                days.addEventListener('keydown', (event) => _moveDayFocus(container, event));
                days.addEventListener('focusin', (event) => {
                    if (_isDataDay(event.target)) {
                        _setDayTabStop(container, event.target);
                    }
                });
            }
            _updateDayFocus(fp);
        },

        createInlineCalendar: function (containerEl, opts) {
            const self = this;
            var hasDataDates = opts.hasDataDates || [];
            var hasMultipleMap = opts.hasMultipleMap || {};
            var currentIssueDateStr = opts.currentIssueDate || null;
            var onDayClickCb = opts.onDayClick || null;

            var fpOpts = {
                locale: opts.locale,
                defaultDate: opts.defaultDate,
                inline: true,
                onDayCreate: function (dObj, dStr, fp, dayElem) {
                    var dateStr = _toISODate(dayElem.dateObj);

                    if (hasDataDates.indexOf(dateStr) !== -1) {
                        dayElem.classList.add('-has-data-');
                    }
                    if (hasMultipleMap[dateStr] && hasMultipleMap[dateStr].length > 1) {
                        dayElem.classList.add('-has-multiple-');
                    }
                    if (dateStr === currentIssueDateStr) {
                        dayElem.classList.add('-current-issue-');
                    }
                },
                onChange: function (selectedDates, dStr, fp) {
                    if (!selectedDates || !selectedDates.length) return;
                    var dateStr = _toISODate(selectedDates[0]);
                    _updateDayFocus(fp);

                    if (hasDataDates.indexOf(dateStr) !== -1 && onDayClickCb) {
                        var dayElem = fp.days.querySelector('.flatpickr-day.selected:not(.prevMonthDay):not(.nextMonthDay)');
                        if (dayElem) {
                            _setDayTabStop(fp.calendarContainer, dayElem);
                        }
                        onDayClickCb(dateStr, selectedDates[0], dayElem);
                    }
                },
            };

            fpOpts.onReady = (selectedDates, dStr, fp) => self._enableInlineKeyboard(fp, opts.labels);
            fpOpts.onMonthChange = _wrapCallback(opts.onMonthChange, (selectedDates, dStr, fp) => _updateDayFocus(fp));
            if (opts.onYearChange) fpOpts.onYearChange = opts.onYearChange;

            return this.create(containerEl, fpOpts);
        },

        // -- Auto-initialization ----------------------------------------------

        init: function () {
            var self = this;

            document.querySelectorAll('[data-datepicker="true"]:not([data-datepicker-initialized])').forEach(function (el) {
                self.create(el);
                el.setAttribute('data-datepicker-initialized', 'true');
            });

            document.querySelectorAll('[data-datepicker-range-group]:not([data-datepicker-initialized])').forEach(function (startEl) {
                var group = startEl.dataset.datepickerRangeGroup;
                var endEl = document.querySelector('[data-datepicker-range-end="' + group + '"]');
                if (endEl) {
                    self.createRange(startEl, endEl);
                    startEl.setAttribute('data-datepicker-initialized', 'true');
                    endEl.setAttribute('data-datepicker-initialized', 'true');
                }
            });

            document.querySelectorAll('[data-datepicker-inline="true"]:not([data-datepicker-initialized])').forEach(function (el) {
                self.createInlineCalendar(el, {
                    locale: self._resolveLocale(el.dataset.datepickerLocale || 'de'),
                    hasDataDates: [],
                    currentIssueDate: el.dataset.datepickerCurrentDate || null,
                    onDayClick: function (dateStr) {},
                    onMonthChange: function (selectedDates, dateStr, instance) {},
                });
                el.setAttribute('data-datepicker-initialized', 'true');
            });
        },

        // -- Lifecycle --------------------------------------------------------

        destroy: function (instance) {
            if (instance && instance.destroy) {
                instance.destroy();
            }
            var idx = this.instances.indexOf(instance);
            if (idx !== -1) {
                this.instances.splice(idx, 1);
            }
        },

        destroyAll: function () {
            this.instances.forEach(function (inst) {
                if (inst && inst.destroy) {
                    inst.destroy();
                }
            });
            this.instances = [];
        },
    };

    return viewer;
})(viewerJS || {});

if (typeof module !== 'undefined' && module.exports) {
    module.exports = viewerJS;
}
