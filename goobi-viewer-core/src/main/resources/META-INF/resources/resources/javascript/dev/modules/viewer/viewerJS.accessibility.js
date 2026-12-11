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
 *
 * @description Contains functions for increased accessibility
 * @version 3.2.0
 * @module viewerJS.accessibility
 */
var viewerJS = (function (viewer) {
    'use strict';

    // Default variables
    var _debug = false;
    let _pseudoButtonsBound = false;
    const _dialogSubmitKey = 'goobiViewerDialogSubmit';
    const _dialogSubmitMaxAge = 60000;

    /**
     * Stores a value in the session storage of the tab; browsers that block the storage are ignored.
     *
     * @param {string} key the storage key
     * @param {string} value the value to store
     * @returns {boolean} true when the value was stored
     */
    const _storeInSession = (key, value) => {
        try {
            sessionStorage.setItem(key, value);
            return true;
        } catch {
            return false;
        }
    };

    /**
     * Reads a JSON value from the session storage of the tab and removes it.
     *
     * @param {string} key the storage key
     * @returns {object|null} the parsed value, or null when it is missing or unreadable
     */
    const _takeFromSession = (key) => {
        try {
            const value = JSON.parse(sessionStorage.getItem(key));
            sessionStorage.removeItem(key);
            return value;
        } catch {
            return null;
        }
    };

    /**
     * Finds an element inside a container; a selector the browser rejects counts as no match.
     *
     * @param {Element} container the element to search in
     * @param {string} selector the CSS selector
     * @returns {Element|null} the first match
     */
    const _findWithin = (container, selector) => {
        try {
            return container.querySelector(selector);
        } catch {
            return null;
        }
    };

    /**
     * Tells whether an element or one of its ancestors below a container is not displayed.
     *
     * @param {Element} element the element to check
     * @param {Element} container the ancestor at which the check ends; its own state does not count
     * @returns {boolean} true when the element is hidden inside the container
     */
    const _hiddenWithin = (element, container) => {
        for (let node = element; node && node !== container; node = node.parentElement) {
            if (getComputedStyle(node).display === 'none') {
                return true;
            }
        }
        return false;
    };

    /**
     * Escapes a text for a place that renders HTML.
     *
     * @param {string} text the text to escape
     * @returns {string} the HTML-safe text
     */
    const _escapeHtml = (text) => String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');

    viewer.accessibility = {
        // Detect if a user uses the tab key to navigate
        // And add/remove a class to the body accordingly
        // The class helps adding styles specific to keyboard navigation
        detectKeyboardUsage: function () {
            // Keyboard is used
            document.body.addEventListener('keydown', function (e) {
                // Check if tab key was pressed
                if (e.keyCode === 9 || e.key == 'Tab') {
                    document.body.classList.add('using-keyboard');
                }
            });
            // Mouse is used
            document.body.addEventListener('mousedown', function () {
                document.body.classList.remove('using-keyboard');
            });
        },

        // Jump to footer if link or button in footer is focused with keyboard (tab)
        jumpToFooter: function () {
            if ($('#pageFooter').length) {
                $(document).on('keydown', function (e) {
                    if (e.which == 9) {
                        setTimeout(function () {
                            if ($('#pageFooter a').is(':focus') || $('#pageFooter button').is(':focus')) {
                                window.scrollTo(0, document.body.scrollHeight);
                            }
                        }, 20);
                    }
                });
            }
        },

        // ###########################
        // WHAT: Make certain elements behave like buttons
        // Condition: Elements must have a role="button" attribute
        // WHY: Sometimes click events are assigned to non interactive elements (like <span>) or <a> tags should actually be marked up as buttons
        // if this markup cannot be changed, these fns create the same ux as a native <button> element when using keyboard navigation or assistive techonlogy

        // Find elements (role="button")
        // Assign an event listener + fire triggerClick()
        findPseudoBtns: function () {
            if (_pseudoButtonsBound) {
                return;
            }
            _pseudoButtonsBound = true;
            document.addEventListener('keydown', (e) => {
                const button = e.target.closest?.('[role="button"]');
                if (button && button === e.target && !e.defaultPrevented) {
                    this.triggerClick.call(button, e);
                }
            });
        },

        // Trigger a click when pressing the space bar or Enter on a Pseudo button
        triggerClick: function (e) {
            if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                this.click();
            }
        },

        /**
         * Shows the "skip to sidebar" link only when it leads somewhere: the sidebar group, where a page has one, must
         * hold content, and the link target must be rendered. Pages without sidebar content hide the sidebar by CSS.
         */
        checkSidebar: function () {
            const sidebar = document.getElementById('sidebarGroup');
            const skipLink = document.getElementById('skip-to-sidebar');
            if (!skipLink) {
                return;
            }
            const href = skipLink.getAttribute('href') || '#sidebar';
            const target = href.startsWith('#') ? document.getElementById(href.slice(1)) : null;
            const groupFilled = !sidebar || sidebar.children.length > 0 || sidebar.textContent.trim().length > 0;
            const targetShown = Boolean(target) && target.getClientRects().length > 0;
            skipLink.style.display = groupFilled && targetShown ? '' : 'none';
        },

        /**
         * Applies keyboard changes of select[data-change-on-confirm] only on Enter. Arrow and letter keys
         * on a closed select fire change at once on Windows, and these selects reload the page on change.
         * Mouse selections and confirmations in the opened list still apply at once; leaving the select
         * or pressing Escape restores the applied value.
         */
        confirmSelectChanges() {
            const selector = 'select[data-change-on-confirm]';
            let keySelect = null;

            const restore = (select) => {
                delete select.dataset.changePending;
                if (select.dataset.appliedValue !== undefined) {
                    select.value = select.dataset.appliedValue;
                }
            };

            const apply = (select) => {
                delete select.dataset.changePending;
                select.dataset.changeApplying = 'true';
                select.dispatchEvent(new Event('change', { bubbles: true }));
                delete select.dataset.changeApplying;
                select.dataset.appliedValue = select.value;
            };

            document.addEventListener('focusin', (e) => {
                const select = e.target.closest?.(selector);
                if (select && !select.dataset.changePending) {
                    select.dataset.appliedValue = select.value;
                }
            });

            document.addEventListener(
                'keydown',
                (e) => {
                    const select = e.target.closest?.(selector);
                    if (!select) {
                        return;
                    }
                    if (select.dataset.appliedValue === undefined) {
                        select.dataset.appliedValue = select.value;
                    }
                    if (e.key === 'Enter') {
                        keySelect = null;
                        if (select.dataset.changePending) {
                            e.preventDefault();
                            apply(select);
                        }
                    } else if (e.key === 'Escape' && select.dataset.changePending) {
                        restore(select);
                    } else if (/^(Arrow|Page)|^(Home|End)$/.test(e.key) || e.key.length === 1) {
                        keySelect = select;
                        setTimeout(() => {
                            if (keySelect === select) {
                                keySelect = null;
                            }
                        }, 150);
                    }
                },
                true
            );

            document.addEventListener(
                'change',
                (e) => {
                    const select = e.target;
                    if (!select.matches?.(selector) || select.dataset.changeApplying) {
                        return;
                    }
                    if (select === keySelect) {
                        e.stopImmediatePropagation();
                        select.dataset.changePending = 'true';
                    } else {
                        select.dataset.appliedValue = select.value;
                    }
                },
                true
            );

            document.addEventListener('focusout', (e) => {
                const select = e.target;
                if (select.matches?.(selector) && select.dataset.changePending) {
                    restore(select);
                }
            });
        },

        /**
         * Puts the focus back on the element that had it before a JSF ajax request when the response
         * replaced that element and the focus fell back to the page body.
         *
         * @param {object} [ajax] the jsfAjax event streams with begin and success, defaults to viewer.jsfAjax
         */
        restoreFocusAfterAjax(ajax = viewer.jsfAjax) {
            if (!ajax?.begin || !ajax?.success) {
                return;
            }
            let focusedId = null;

            ajax.begin.subscribe(() => {
                focusedId = document.activeElement?.id || null;
            });

            ajax.success.subscribe(() => {
                const focusLost = !document.activeElement || document.activeElement === document.body;
                const target = focusedId ? document.getElementById(focusedId) : null;
                focusedId = null;
                if (focusLost && target) {
                    target.focus({ preventScroll: true });
                }
            });
        },

        /**
         * Remembers which dialog form was sent, so that its error messages can be shown in the dialog after the page reload.
         * Forms opt in with data-reopen-on-error and contain an empty [data-form-errors] container.
         * A form in a collapsed part of the dialog names the control that opens this part in data-error-reveal.
         */
        rememberDialogSubmits() {
            document.addEventListener(
                'submit',
                (e) => {
                    const form = e.target.closest?.('form[data-reopen-on-error]');
                    if (form?.id && form.closest('.modal')) {
                        _storeInSession(_dialogSubmitKey, JSON.stringify({ form: form.id, time: Date.now() }));
                    }
                },
                true
            );
        },

        /**
         * After a page reload caused by a dialog form, moves the error messages of the page into that form, re-opens the dialog
         * and focuses the field named in data-error-focus, else the message. Fields matching data-error-fields are marked invalid.
         * A control named in data-error-reveal is looked up inside the dialog and clicked first. Without that control the messages
         * stay where they are, and when the form is still hidden afterwards they are shown as toasts.
         *
         * @returns {boolean} true when the messages were shown in a dialog
         */
        showErrorsInDialog() {
            const submit = _takeFromSession(_dialogSubmitKey);
            if (!submit || Date.now() - submit.time > _dialogSubmitMaxAge) {
                return false;
            }

            const form = document.getElementById(submit.form);
            const dialog = form?.closest('.modal');
            const box = form?.querySelector('[data-form-errors]');
            const errors = [...document.querySelectorAll('.messages #messages > .alert-danger')].filter((item) => item.textContent.trim());
            if (!dialog || !box || errors.length === 0) {
                return false;
            }
            const reveal = form.dataset.errorReveal ? _findWithin(dialog, form.dataset.errorReveal) : null;
            if (form.dataset.errorReveal && !reveal) {
                return false;
            }

            const texts = errors.map((item) => item.textContent.trim());
            const formText = form.textContent;
            const boxText = texts.filter((text) => !formText.includes(text)).join(' ');
            errors.forEach((item) => item.remove());
            box.textContent = boxText;
            box.hidden = !boxText;

            const fields = form.dataset.errorFields ? [...form.querySelectorAll(form.dataset.errorFields)] : [];
            const describedBy = new Map(fields.map((field) => [field, field.getAttribute('aria-describedby')]));
            fields.forEach((field) => {
                field.setAttribute('aria-invalid', 'true');
                field.setAttribute('aria-describedby', [describedBy.get(field), box.id].filter(Boolean).join(' '));
            });

            let target = form.dataset.errorFocus ? form.querySelector(form.dataset.errorFocus) : null;
            if (!target && !box.hidden) {
                box.tabIndex = -1;
                target = box;
            }
            target = target || [...form.querySelectorAll('input:not([type=hidden]), select, textarea')].find((field) => !_hiddenWithin(field, form));

            const $dialog = $(dialog);
            const resetForm = () => {
                box.hidden = true;
                fields.forEach((field) => {
                    field.removeAttribute('aria-invalid');
                    if (describedBy.get(field)) {
                        field.setAttribute('aria-describedby', describedBy.get(field));
                    } else {
                        field.removeAttribute('aria-describedby');
                    }
                });
            };
            const onHidden = () => {
                resetForm();
                [...document.querySelectorAll('[data-target]')].find((el) => el.getAttribute('data-target') === `#${dialog.id}` && el.getClientRects().length > 0)?.focus();
            };
            $dialog.one('hidden.bs.modal', onHidden);
            const show = () => {
                reveal?.click();
                if (reveal && _hiddenWithin(form, dialog)) {
                    $dialog.off('hidden.bs.modal', onHidden);
                    resetForm();
                    box.textContent = '';
                    texts.forEach((text) => viewer.swaltoasts?.error(_escapeHtml(text)));
                } else if ($dialog.is(':visible')) {
                    target?.focus();
                } else {
                    $dialog.one('shown.bs.modal', () => target?.focus()).modal('show');
                }
            };
            if ($dialog.is(':visible')) {
                show();
            } else {
                setTimeout(show, 0);
            }
            return true;
        },

        /**
         * After a page reload, moves the focus to the first field a form has marked as invalid. Forms opt in with data-focus-invalid.
         *
         * @returns {boolean} true when a field took the focus
         */
        focusFirstInvalidField() {
            const field = document.querySelector('form[data-focus-invalid] [aria-invalid="true"]');
            if (!field) {
                return false;
            }
            field.focus();
            return true;
        },

        /**
         * Returns the shared, visually hidden status region that announces short messages, creating it on first use.
         *
         * @returns {HTMLElement} the live region
         */
        getAnnouncer() {
            let region = document.getElementById('viewerAnnouncer');
            if (!region) {
                region = document.createElement('div');
                region.id = 'viewerAnnouncer';
                region.className = 'sr-only';
                region.setAttribute('role', 'status');
                region.setAttribute('aria-atomic', 'true');
                document.body.appendChild(region);
            }
            return region;
        },

        /**
         * Reads a short status message to screen reader users, e.g. after copying to the clipboard.
         *
         * @param {string} message the text to announce
         */
        announce(message) {
            if (!message) {
                return;
            }
            const region = this.getAnnouncer();
            region.textContent = '';
            setTimeout(() => {
                region.textContent = message;
            }, 100);
        },

        // ###########################

        init: function () {
            if (_debug) console.log('init `viewerJS.accessibility`');
            this.detectKeyboardUsage();
            this.jumpToFooter();
            this.findPseudoBtns();
            this.checkSidebar();
            this.confirmSelectChanges();
            this.restoreFocusAfterAjax();
            this.getAnnouncer();
            this.rememberDialogSubmits();
        },
    };

    return viewer;
})(viewerJS || {});

// CommonJS export for Jest. No-op in the browser where `module` is undefined.
if (typeof module !== 'undefined' && module.exports) {
    module.exports = viewerJS;
}
