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
 * Creates a visible popup by attaching a copy of the given <popup> Element to the body and offsetting it to the appropriate position
 * The popup closes on a click anywhere outside of it, removing its associated eventhandlers in the process
 *
 * @version 3.2.0
 * @module viewerJS.popovers
 * @requires jQuery
 *
 */
var viewerJS = (function (viewer) {
    'use strict';

    const _debug = false;

    const _triggerElementSelector = '[data-popover-element]';
    const _popoverSelectorAttribute = 'data-popover-element';
    const _popoverTitleAttribute = 'data-popover-title';
    const _popoverPlacementAttribute = 'data-popover-placement';
    const _popoverClassAttribute = 'data-popover-class';
    const _popoverTemplate = "<div class='popover' role='tooltip'><div class='arrow'></div><h2 class='popover-title-custom'>#{title}</h2><div class='popover-body'></div></div>";
    const _popoverTemplateNoTitle = "<div class='popover' role='tooltip'><div class='arrow'></div><div class='popover-body'></div></div>";
    const _popoverTemplateDefault = "<div class='popover' role='tooltip'><div class='arrow'></div><h3 class='popover-header'></h3><div class='popover-body'></div></div>";
    const _dismissPopoverAttribute = 'data-popover-dismiss';
    const _clickOutside = 'click-outside';
    const _popoverOnShowAttribute = 'data-popover-onshow';
    const _popoverOnCloseAttribute = 'data-popover-onclose';
    const _popoverWidth = 250; //rounded max-width of bootstrap-popovers
    const _closeHandlerKey = 'popoverCloseHandler';
    const _focusableSelector =
        'a[href], button:not([disabled]), input:not([disabled]):not([type=hidden]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

    viewer.popovers = {
        /**
         * The open popover of a trigger. A trigger without aria-describedby falls back to the popover Bootstrap keeps
         * for it; looking up a missing id would find an element whose id is the text "null".
         *
         * @param {HTMLElement} trigger the element that opens the popover
         * @param {HTMLElement} [fallback] the popover element known to Bootstrap
         * @returns {HTMLElement|null}
         */
        findTip(trigger, fallback) {
            const id = trigger.getAttribute('aria-describedby');
            return (id && document.getElementById(id)) || fallback || null;
        },
        init: function () {
            $(_triggerElementSelector).each((index, element) => {
                let $element = $(element);
                let popoverSelector = $element.attr(_popoverSelectorAttribute);
                let $popover = $(popoverSelector);
                if ($popover.length === 1) {
                    this.initPopover($element, $popover);
                } else if ($popover.length > 1) {
                    console.error("Found more than one popover matching selector '" + popoverSelector + "'. Cannot initialize popover");
                } else {
                    console.error("Found no popover matching selector '" + popoverSelector + "'. Cannot initialize popover");
                }
            });
        },

        initPopover: function ($trigger, $popover) {
            //add manual show shandler
            $trigger.on('click', () => {
                if ($trigger.data('bs.tooltip')) {
                    $trigger.tooltip('hide');
                }
                $trigger.popover('toggle');
            });
            _bindPopoverKeyboard($trigger);

            //add dismiss handler if configured
            if ($trigger.attr(_dismissPopoverAttribute) === _clickOutside) {
                $trigger.on('shown.bs.popover', (event) => {
                    this.addCloseHandler($trigger);
                });
                $trigger.on('hidden.bs.popover', () => {
                    _removeCloseHandler($trigger);
                });
            }

            let config = _createPopoverConfig($trigger, $popover);

            $popover.find("[data-popover='close']").on('click', () => {
                $trigger.popover('hide');
            });

            if (config.onShow) {
                $trigger.on('shown.bs.popover', config.onShow);
            }

            if (config.onClose) {
                $trigger.on('hidden.bs.popover', config.onClose);
            }

            $trigger.popover(config);
        },

        fromEvent(anchor, event, popoverSelector, config) {
            if (_debug) {
                console.log('Popovers.fromEvent ', event);
                console.log('Popovers.fromEvent ', popoverSelector);
                console.log('Popovers.fromEvent ', config);
            }

            if (config == undefined) {
                config = {};
            }

            config.html = true;
            config.content = $(popoverSelector).get(0);
            config.trigger = 'manual';
            if (config.title != undefined && config.title.length == 0) {
                config.template = _popoverTemplateNoTitle;
            }

            let popover = $(anchor)
                .popover(config)
                .one('shown.bs.popover', function () {
                    viewer.popovers.addCloseHandler($(anchor));
                    let $wrapper = $(popoverSelector).closest('.popover');
                    let $arrow = $wrapper.find('.arrow');
                    $wrapper.offset({ top: 0, left: 0 });

                    $wrapper.offset({
                        top: event.pageY - Math.ceil($wrapper.height() / 2) + (config.offset && config.offset.top ? config.offset.top : 0),
                        left: event.pageX + $arrow.outerWidth() + (config.offset && config.offset.left ? config.offset.left : 0),
                    });

                    $(popoverSelector)
                        .find("[data-popover='close']")
                        .on('click', () => {
                            $(anchor).popover('hide');
                        });

                    $arrow.css('top', '50%');
                    if (config.onShow) {
                        config.onShow();
                    }
                })
                .one('hide.bs.popover', function () {
                    $(popoverSelector).find("[data-popover='close']").off('click');
                    if (config.onClose) {
                        config.onClose();
                    }
                })
                .popover('show');

            return popover;
        },

        /**
         * Closes the popover of the trigger on the next click outside of any popover. Each trigger keeps its own
         * handler, so closing one popover never removes the handler of another one that is open.
         *
         * @param {jQuery} $trigger the element that opened the popover
         */
        addCloseHandler: function ($trigger) {
            _removeCloseHandler($trigger);
            const handler = (event) => {
                if ($(event.target).closest('.popover').length === 0) {
                    $trigger.popover('hide');
                    _removeCloseHandler($trigger);
                }
            };
            $trigger.data(_closeHandlerKey, handler);
            $('body').on('click.popover', handler);
        },
    };

    /**
     * Makes a popover usable by keyboard: it becomes a named dialog, the focus moves into it when it opens, Escape and Tab
     * past its first or last control close it and return the focus to the trigger, and the trigger reports its state.
     * Closing it also drops a pending click-outside handler, so the next click on the trigger opens it again.
     * Triggers that another module already bound (data-a11y-bound) are left alone.
     *
     * @param {jQuery} $trigger the element that opens the popover
     */
    function _bindPopoverKeyboard($trigger) {
        const trigger = $trigger.get(0);
        if (!trigger || trigger.dataset.a11yBound === 'true') {
            return;
        }
        trigger.dataset.a11yBound = 'true';
        trigger.setAttribute('aria-haspopup', 'dialog');
        trigger.setAttribute('aria-expanded', 'false');

        const getTip = () => viewer.popovers.findTip(trigger, $trigger.data('bs.popover')?.tip);
        const close = () => {
            $trigger.popover('hide');
            trigger.focus();
        };
        const visibleControls = (tip) => [...tip.querySelectorAll(_focusableSelector)].filter((el) => el.getClientRects().length > 0);

        $trigger.on('shown.bs.popover', () => {
            trigger.setAttribute('aria-expanded', 'true');
            const tip = getTip();
            if (!tip) {
                return;
            }
            tip.setAttribute('role', 'dialog');
            const name =
                trigger.getAttribute('data-popover-aria-label') ||
                trigger.getAttribute('aria-label') ||
                trigger.getAttribute(_popoverTitleAttribute) ||
                trigger.getAttribute('data-original-title') ||
                trigger.textContent.trim();
            if (name) {
                tip.setAttribute('aria-label', name);
            }
            if (tip.dataset.keyboardBound !== 'true') {
                tip.dataset.keyboardBound = 'true';
                tip.addEventListener('keydown', (e) => {
                    if (e.key === 'Escape') {
                        e.preventDefault();
                        e.stopPropagation();
                        close();
                    } else if (e.key === 'Tab') {
                        const controls = visibleControls(tip);
                        const edge = e.shiftKey ? controls[0] : controls[controls.length - 1];
                        if (controls.length === 0 || document.activeElement === edge || document.activeElement === tip) {
                            e.preventDefault();
                            close();
                        }
                    }
                });
            }
            const first = visibleControls(tip)[0];
            if (first) {
                first.focus();
            } else {
                tip.tabIndex = -1;
                tip.focus();
            }
        });

        let focusWasInside = false;
        $trigger.on('hide.bs.popover', () => {
            focusWasInside = Boolean(getTip()?.contains(document.activeElement));
        });

        $trigger.on('hidden.bs.popover', () => {
            trigger.setAttribute('aria-expanded', 'false');
            _removeCloseHandler($trigger);
            if (focusWasInside && (!document.activeElement || document.activeElement === document.body)) {
                trigger.focus({ preventScroll: true });
            }
        });
    }

    /**
     * Removes the click-outside handler that belongs to the trigger, if there is one.
     *
     * @param {jQuery} $trigger the element that opened the popover
     */
    function _removeCloseHandler($trigger) {
        const handler = $trigger.data(_closeHandlerKey);
        if (handler) {
            $('body').off('click.popover', handler);
            $trigger.removeData(_closeHandlerKey);
        }
    }

    function _createPopoverConfig($trigger, $popover) {
        let config = {
            html: true,
            content: $popover.get(0),
            trigger: 'manual',
        };

        let placement = $trigger.attr(_popoverPlacementAttribute);
        if (placement) {
            config.placement = placement;
        } else {
            //default placement is right. But without sufficient space, place the popover left
            let windowRight = $(window).width();
            let triggerPos = $trigger.offset().left;
            let remainingSpace = windowRight - triggerPos - _popoverWidth;
            config.placement = remainingSpace < 0 ? 'left' : 'right';
        }

        let onShow = $trigger.attr(_popoverOnShowAttribute);
        if (onShow) {
            config.onShow = viewerJS.helper.getFunctionByName(onShow, window);
        }

        let onClose = $trigger.attr(_popoverOnCloseAttribute);
        if (onClose) {
            config.onClose = viewerJS.helper.getFunctionByName(onClose, window);
        }

        let title = $trigger.attr(_popoverTitleAttribute);
        if (title != undefined) {
            if (title.length) {
                config.template = _popoverTemplate.replace('#{title}', title);
            } else {
                config.template = _popoverTemplateNoTitle;
            }
        }

        let popoverClass = $trigger.attr(_popoverClassAttribute);
        if (popoverClass) {
            config.template = (config.template || _popoverTemplateDefault).replace("class='popover'", "class='popover " + popoverClass + "'");
        }
        return config;
    }

    return viewer;
})(viewerJS || {}, jQuery);

// CommonJS export for Jest. No-op in the browser where `module` is undefined.
if (typeof module !== 'undefined' && module.exports) {
    module.exports = viewerJS;
}
