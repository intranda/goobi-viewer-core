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
 * Extends the jQuery UI slider widget for every page that loads jQuery UI:
 *
 * - Touch and pen: handles are dragged and the track is tapped through Pointer Events.
 *   jQuery UI itself only listens to mouse events, and Touch Punch (which maps touch to
 *   mouse events) is not loaded in every template, blocks page scrolling on the slider
 *   and gets stuck when the browser cancels a touch. A sideways drag moves the slider, a
 *   swipe across it scrolls the page (touch-action), and the value is committed when the
 *   finger is lifted.
 * - A press that leaves the values as they were (e.g. a tap on a handle) reports no
 *   change, so pages that reload on change do not reload for nothing.
 * - Accessibility: with the option handleLabels the handles get the slider role, a label
 *   and their current value, minimum and maximum (WAI-ARIA multi-thumb slider pattern).
 *
 * New options:
 * - handleLabels {Array<String>}: labels of the handles in reading order, the handle
 *   holding the lower value first ([start, end] for a range). Turns on the ARIA attributes.
 * - ariaValue {Function}: maps a slider value to the value announced, e.g. a list index
 *   or a mirrored right-to-left value to the year it stands for. Default: the value itself.
 * - ariaValueText {Function}: maps a slider value to a text announced instead of the number.
 *
 * @module viewerJS.uiSlider
 * @requires jQuery, jQuery UI
 */
var viewerJS = (function (viewer) {
    'use strict';

    /** Distance in px a touch must move along the slider before it counts as a drag. */
    const DRAG_THRESHOLD = 6;

    function isTouchOrPen(event) {
        const pointerType = event.originalEvent && event.originalEvent.pointerType;
        return pointerType === 'touch' || pointerType === 'pen';
    }

    function sameValues(a, b) {
        return a.length === b.length && a.every((value, i) => value === b[i]);
    }

    viewer.uiSlider = {
        DRAG_THRESHOLD: DRAG_THRESHOLD,

        /**
         * Extends $.ui.slider. Does nothing without jQuery UI or when already extended.
         * @param {jQuery} $ the jQuery instance that carries jQuery UI
         */
        extend: function ($) {
            if (!$ || !$.ui || !$.ui.slider || $.ui.slider.prototype._viewerExtended) {
                return;
            }

            const extension = {
                options: {
                    handleLabels: null,
                    ariaValue: null,
                    ariaValueText: null,
                },

                _viewerExtended: true,

                _create: function () {
                    this._pointer = null;
                    this._super();
                    this._on(this.element, {
                        pointerdown: '_pointerDown',
                        pointermove: '_pointerMove',
                        pointerup: '_pointerUp',
                        pointercancel: '_pointerCancel',
                    });
                },

                _destroy: function () {
                    this.element.css('touch-action', '');
                    this.handles.removeAttr('role aria-label aria-valuemin aria-valuemax aria-valuenow aria-valuetext aria-orientation aria-disabled');
                    this._super();
                },

                /** Lets the browser scroll across the slider and hands drags along it to the slider. */
                _detectOrientation: function () {
                    this._super();
                    this.element.css('touch-action', this.orientation === 'horizontal' ? 'pan-y' : 'pan-x');
                },

                _currentValues: function () {
                    return this._hasMultipleValues() ? this.values() : [this.value()];
                },

                // ----- touch and pen input -----

                _pointerDown: function (event) {
                    const original = event.originalEvent;
                    if (!isTouchOrPen(event) || !original.isPrimary || original.button > 0 || this._pointer) {
                        return;
                    }
                    // Keeps the browser from sending the compatibility mouse events of this touch,
                    // which jQuery UI would handle a second time. Scrolling is left to touch-action.
                    event.preventDefault();
                    try {
                        this.element[0].setPointerCapture(original.pointerId);
                    } catch (e) {
                        // Without pointer capture the moves still reach the slider as long as the
                        // finger stays on it; touch pointers are captured implicitly anyway.
                    }
                    this._pointer = { id: original.pointerId, down: event, dragging: false };
                },

                _pointerMove: function (event) {
                    const pointer = this._pointer;
                    if (!pointer || event.originalEvent.pointerId !== pointer.id) {
                        return;
                    }
                    if (!pointer.dragging) {
                        const start = pointer.down.originalEvent;
                        const dx = event.originalEvent.clientX - start.clientX;
                        const dy = event.originalEvent.clientY - start.clientY;
                        const along = Math.abs(this.orientation === 'horizontal' ? dx : dy);
                        const across = Math.abs(this.orientation === 'horizontal' ? dy : dx);
                        // Until the finger clearly moves along the slider, it may still become a
                        // scroll of the page, which the browser announces with pointercancel.
                        if (along < DRAG_THRESHOLD || along <= across) {
                            return;
                        }
                        if (!this._capturePointer(pointer.down)) {
                            this._pointer = null;
                            return;
                        }
                        this._mouseStart(pointer.down);
                        pointer.dragging = true;
                    }
                    event.preventDefault();
                    this._mouseDrag(event);
                },

                _pointerUp: function (event) {
                    const pointer = this._pointer;
                    if (!pointer || event.originalEvent.pointerId !== pointer.id) {
                        return;
                    }
                    this._pointer = null;
                    if (pointer.dragging) {
                        this._mouseStop(event);
                    } else if (this._capturePointer(pointer.down)) {
                        // A tap: moves the nearest handle to the tapped position, like a click.
                        this._mouseStop(event);
                    }
                },

                _pointerCancel: function (event) {
                    const pointer = this._pointer;
                    if (!pointer || event.originalEvent.pointerId !== pointer.id) {
                        return;
                    }
                    this._pointer = null;
                    if (pointer.dragging) {
                        // Keeps the values the handle was dragged to, as they are on screen.
                        this._mouseStop(event);
                    }
                },

                /**
                 * Starts a slide where the finger went down. jQuery UI leaves a handle where it is
                 * when it is pressed while hovered by the mouse, and only grabs it. A finger does not
                 * hover, so the touched handle is marked as hovered for the moment of the capture;
                 * otherwise it would jump by up to half its width to the point under the finger.
                 */
                _capturePointer: function (event) {
                    const $handle = $(event.target).closest('.ui-slider-handle', this.element[0]);
                    const markHover = $handle.length > 0 && !$handle.hasClass('ui-state-hover');
                    if (markHover) {
                        $handle.addClass('ui-state-hover');
                    }
                    try {
                        return this._mouseCapture(event);
                    } finally {
                        if (markHover) {
                            $handle.removeClass('ui-state-hover');
                        }
                    }
                },

                // Touch Punch maps touch events to mouse events for every jQuery UI mouse widget.
                // Sliders get touch through pointer events, so Touch Punch must keep out of them.
                _touchStart: $.noop,
                _touchMove: $.noop,
                _touchEnd: $.noop,

                // ----- no change event for a press without a change -----

                _mouseCapture: function (event) {
                    const before = this._currentValues();
                    const captured = this._super(event);
                    this._valuesAtCapture = captured ? before : null;
                    return captured;
                },

                _mouseStop: function (event) {
                    this._suppressChange = !!this._valuesAtCapture && sameValues(this._valuesAtCapture, this._currentValues());
                    this._valuesAtCapture = null;
                    try {
                        return this._super(event);
                    } finally {
                        this._suppressChange = false;
                    }
                },

                _change: function (event, index) {
                    if (!this._suppressChange) {
                        this._super(event, index);
                    }
                },

                // ----- accessibility -----

                _refreshValue: function () {
                    this._super();
                    this._refreshAria();
                },

                _setOption: function (key, value) {
                    this._super(key, value);
                    this._refreshAria();
                },

                /** Sets role, label and value attributes on the handles when handleLabels is given. */
                _refreshAria: function () {
                    const o = this.options;
                    if (!this.handles || !o.handleLabels) {
                        return;
                    }
                    const toAria = typeof o.ariaValue === 'function' ? o.ariaValue : (value) => value;
                    const values = this._currentValues();
                    const ends = [toAria(this._valueMin()), toAria(this._valueMax())];
                    const lowest = Math.min(ends[0], ends[1]);
                    const highest = Math.max(ends[0], ends[1]);
                    // A slider mirrored for right-to-left layouts holds the lowest value in its last handle.
                    const ascending = ends[1] >= ends[0];
                    const isRange = values.length === 2 && o.range === true;
                    const orientation = this.orientation;

                    this.handles.each(function (i) {
                        const readingIndex = ascending ? i : values.length - 1 - i;
                        let min = lowest;
                        let max = highest;
                        // The handles of a range cannot pass each other.
                        if (isRange) {
                            const other = toAria(values[1 - i]);
                            if (readingIndex === 0) {
                                max = other;
                            } else {
                                min = other;
                            }
                        }
                        $(this).attr({
                            role: 'slider',
                            'aria-label': o.handleLabels[readingIndex] || null,
                            'aria-valuemin': min,
                            'aria-valuemax': max,
                            'aria-valuenow': toAria(values[i]),
                            'aria-valuetext': typeof o.ariaValueText === 'function' ? o.ariaValueText(values[i]) : null,
                            'aria-orientation': orientation,
                            'aria-disabled': o.disabled ? 'true' : null,
                        });
                    });
                },
            };

            $.widget('ui.slider', $.ui.slider, extension);
        },
    };

    if (typeof jQuery !== 'undefined') {
        viewer.uiSlider.extend(jQuery);
    }

    return viewer;
})(viewerJS || {});

// CommonJS export for Jest. No-op in the browser where `module` is undefined.
if (typeof module !== 'undefined' && module.exports) {
    module.exports = viewerJS;
}
