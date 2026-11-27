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
 * Module which initializes a masonry grid.
 *
 * @version 3.2.0
 * @module cmsJS.masonry
 * @requires jQuery
 */
var cmsJS = (function (cms) {
    'use strict';

    // variables
    var _debug = false;
    var _data = null;
    var _lazyGrid = null;
    var _defaults = {
        $grid: null,
        loaderSelector: '.tpl-masonry__loader',
        language: 'de',
    };

    cms.masonry = {
        /**
         * Method which initializes the Masonry Grid.
         *
         * @method init
         * @param {Object} config An config object which overwrites the defaults.
         * @param {Object} config.$grid An jQuery object which represents the grid
         * container.
         * @param {Object} data An data object which contains the images sources for the
         * grid.
         */
        init: function (configuration, data) {
            if (_debug) {
                console.log('##############################');
                console.log('cmsJS.masonry.init');
                console.log('##############################');
                console.log('cmsJS.masonry.init: config - ', configuration);
                console.log('cmsJS.masonry.init: data - ', data);
            }

            var config = $.extend(true, {}, _defaults, configuration);

            // show loader
            $(config.loaderSelector).show();

            // render grid
            _renderMasonryGrid(data, config);

            let $images = config.$grid.find('img');
            let promises = [];
            $images.each((index, element) => {
                let promise = new Promise((res, rej) => {
                    element.onload = (e) => res(e);
                    element.onerror = (e) => rej(e);
                });
                promises.push(promise);
            });

            Promise.allSettled(promises)
                .then((array) => {
                    //console.log("all images loaded in ", config.$grid, array);
                    // init Masonry after all images have loaded
                    config.$grid.masonry({
                        itemSelector: '.grid-item',
                        columnWidth: '.grid-sizer',
                        gutter: '.gutter-sizer',
                        percentPosition: true,
                    });
                })
                .catch((e) => {
                    console.log('error when trying to detect all images loaded', e);
                });

            // fade in grid after rendering
            config.$grid.on('layoutComplete', function (event, laidOutItems) {
                // hide loader
                $(config.loaderSelector).hide();
                // show images
                config.$grid.addClass('ready');
            });
        },
    };

    /**
     * Method which renders the masonry grid. A tile with a link is one link around title, caption and image, so it is one tab stop;
     * the title is hidden from assistive technology where the caption heading repeats it, and the image needs no alternative of its own.
     *
     * @method _renderMasonryGrid
     * @param {Object} data An data object which contains the images sources for the grid.
     */
    function _renderMasonryGrid(data, config) {
        if (_debug) {
            console.log('---------- _renderMasonryGrid() ----------');
            console.log('_renderMasonryGrid: data = ', data);
        }

        // create items
        data.mediaItems.forEach(function (item) {
            const $gridItem = $('<div />').addClass(`grid-item ${item.important ? 'important ' : ''}${item.tags.join(' ')}`);
            const label = viewerJS.getMetadataValue(item.label, config.language);
            const description = viewerJS.getMetadataValue(item.description, config.language);

            let image = item.image['@id'];
            if (item.image.service) {
                image = item.image.service['@id'] + '/full/max/0/default.jpg';
            }

            const $content = item.link ? $('<a />').attr('href', item.link) : $gridItem;

            if (label) {
                const $gridItemTitle = $('<div />').addClass('grid-item-title').text(label);
                if (description) {
                    $gridItemTitle.attr('aria-hidden', 'true');
                }
                $content.append($gridItemTitle);
            }

            if (description) {
                // Use .text() on a dedicated <span> rather than .html('<span>' + description + '</span>')
                // to prevent stored XSS via CMS media description (CWE-79). The description field is
                // backed by a plain-text <h:inputTextarea> in adminCmsMedia, so plain-text rendering
                // matches the editorial intent and removes any HTML interpretation surface.
                const $gridItemCaption = $('<div />').addClass('grid-item-caption');
                if (label) {
                    $gridItemCaption.append($('<h2 />').addClass('h3').text(label));
                }
                $gridItemCaption.append($('<span></span>').text(description));
                $content.append($gridItemCaption);
            }

            // A linked tile without label and description is named by its target, so the link is never empty.
            const alt = item.link && !label && !description ? item.link : '';
            $content.append($('<img />').attr('src', image).attr('alt', alt).addClass('img-fluid'));

            if (item.link) {
                $gridItem.append($content);
            }
            config.$grid.append($gridItem);
        });
    }

    return cms;
})(cmsJS || {}, jQuery);

// CommonJS export for Jest. No-op in the browser where `module` is undefined.
if (typeof module !== 'undefined' && module.exports) {
    module.exports = cmsJS;
}
