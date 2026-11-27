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
 * Module to manage the data table features.
 *
 * @version 3.2.0
 * @module viewerJS.clipboard
 * @requires jQuery
 */
var viewerJS = (function (viewer) {
    'use strict';

    const _defaultSelector = '[data-copy-value]';

    viewer.clipboard = {
        init: function (selector, dataTarget) {
            /* SYNTAX TO DEFINE NON STANDARD TARGET SELECTOR/VALUE:
				viewerJS.clipboard.init("[data-copy-special-selector]", "data-copy-special-value");
				first the data attribute as selector for the tooltip + then the data attribute for the value
			*/

            if (!selector) {
                var tooltipValueSelector = _defaultSelector;
            } else {
                var tooltipValueSelector = selector;
            }

            // ACTIVATE TOOLTIP ONLY IF DATA COPY VALUE SELECTORS AVAILABLE
            $(tooltipValueSelector)
                // .attr("tabindex", 0)
                .tooltip({ trigger: 'manual' })

                .mouseenter((event) => {
                    $('[data-toggle="tooltip"]').tooltip('hide');
                    $(event.currentTarget).tooltip('show');
                    $('.tooltip').on('mouseleave', function () {
                        $(event.currentTarget).tooltip('hide');
                    });
                })

                .mouseleave((event) => {
                    setTimeout(() => {
                        if (!$('.tooltip:hover').length) $(event.currentTarget).tooltip('hide');
                    }, 100);
                })

                // show tooltips on (keyboard) focus
                .focus((event) => {
                    $(event.currentTarget).tooltip('show');
                })
                .blur((event) => {
                    $(event.currentTarget).tooltip('hide');
                });

            /* Listen for the "escape key" so tool tips can easily be hidden */
            $('body').keydown((event) => {
                if (event.keyCode === 27) {
                    $(tooltipValueSelector).tooltip('hide');
                }
            });

            // COPY BUTTON VAR
            var copyClipboardButton = $(tooltipValueSelector);

            $(copyClipboardButton)
                .off('click.clipboard')
                .on('click.clipboard', function () {
                    var thisCopyButton = $(this);

                    // GET VALUE OF DATA ATTRIBUTE COPY VALUE
                    // define dataTarget to get other data attribute value than data-copy-value
                    if (!dataTarget) {
                        var copyValue = $(this).data('copy-value');
                        // console.log('datatarget is OFF ' + dataTarget);
                    } else {
                        var copyValue = $(this).attr(dataTarget);
                        // console.log('datatarget is ON ' + dataTarget);
                        // console.log('value of special: ' + copyValue);
                    }

                    // var copyValue = $(this).data('copy-value');
                    // console.log(copyValue);

                    // CREATE TEMPORARY TEXTAREA TO COPY VALUE INTO CLIPBOARD
                    var $temp = $('<textarea />');
                    $('body').append($temp);
                    $temp.val(copyValue).select();
                    document.execCommand('copy');
                    $temp.remove();

                    // CHANGE TOOLTIP TO COPY DONE MESSAGE
                    const copyThisMessage = $(thisCopyButton).data('original-title');

                    const showCopyDone = (copyDoneMessage) => {
                        $(thisCopyButton).tooltip('hide');
                        $(thisCopyButton).tooltip('dispose');
                        $(thisCopyButton).tooltip({ trigger: 'manual', placement: 'top', title: 'Copy' });
                        $(thisCopyButton).attr('data-original-title', copyDoneMessage);
                        $(thisCopyButton).tooltip('show');
                        viewer.accessibility?.announce?.(copyDoneMessage);

                        setTimeout(() => {
                            $(thisCopyButton).tooltip('hide');
                            $(thisCopyButton).on('hidden.bs.tooltip', () => {
                                $(thisCopyButton).tooltip('dispose');
                                $(thisCopyButton).attr('data-original-title', copyThisMessage);
                                $(thisCopyButton).tooltip({ trigger: 'hover', placement: 'top', title: copyThisMessage });
                            });
                        }, 2000);
                    };

                    const ownDoneMessage = $(thisCopyButton).data('copy-done-msg');
                    if (ownDoneMessage || !viewer.translator?.addTranslations) {
                        showCopyDone(ownDoneMessage || 'Copied to clipboard');
                    } else {
                        viewer.translator
                            .addTranslations(['copyUrlDone'])
                            .then(() => showCopyDone(viewer.translator.translate('copyUrlDone')))
                            .catch(() => showCopyDone('Copied to clipboard'));
                    }

                    $(this).focus();
                });
        },
    };

    return viewer;
})(viewerJS || {}, jQuery);
