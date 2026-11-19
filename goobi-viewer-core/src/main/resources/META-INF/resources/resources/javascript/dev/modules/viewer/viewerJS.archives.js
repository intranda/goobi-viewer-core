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
 */

var viewerJS = (function (viewer) {
    'use strict';

    var _debug = false;

    var _defaults = {
        initHcSticky: false,
        initSearch: false,
        initTextTree: false,
        // refresh hcSticky automatically when the height of a sticky column changes (e.g. lazy loaded images, expanded tree entries)
        observeStickyResize: true,
    };

    const _pageBatchSize = 24;

    const _singleImageWidths = [400, 800, 1200];

    const _singleImageDefaultWidth = 800;

    const _stackedLayoutMaxWidth = 992;

    const _singleImageSizes = `(max-width: ${_stackedLayoutMaxWidth}px) 100vw, 60vw`;

    viewer.archives = {
        recordPi: '', //pi of the current record. Read from [data-name="recordPi"] and used to create image display and record links
        init: function (config) {
            if (_debug) {
                console.log('##############################');
                console.log('viewer.archivesSeparate.init');
                console.log('##############################');
                console.log('viewer.archivesSeparate.init: config - ', config);
            }
            this.config = $.extend(true, {}, _defaults, config);
            $('.archives__object-image').hide();

            jQuery(document).ready(($) => {
                this.initImageDisplay();

                if (this.config.initHcSticky) {
                    this.initHcStickyWithChromeHack();
                    if (this.config.observeStickyResize) {
                        this.initStickyResizeObserver();
                    }
                }
                viewerJS.jsfAjax.success.pipe(rxjs.operators.filter((e) => $(e.source).attr('data-select-entry') != undefined)).subscribe((e) => {
                    $('.archives__object-image').hide();
                    this.initImageDisplay().then(() => {
                        if (this.config.initHcSticky) {
                            this.refreshStickyWithChromeHack();
                        }
                        this.setLocation(e.source);
                    });
                });

                if (this.config.initSearch) {
                    this.initSearch();
                }

                if (this.config.initTextTree) {
                    this.initTextTree();
                }

                // execute when expanding or collapsing entries after ajax success
                viewerJS.jsfAjax.success.pipe(rxjs.operators.filter((e) => $(e.source).attr('data-expand-entry') != undefined)).subscribe((e) => {
                    $('.archives__object-image').hide();
                    this.initImageDisplay().then(() => {
                        if (this.config.initHcSticky) {
                            this.refreshStickyWithChromeHack();
                        }
                    });
                });
            });
        },

        initImageDisplay() {
            let $recordPiInput = $('[data-name="recordPi"]');
            //console.log("record pi", $recordPiInput, $recordPiInput.val());
            this.hideLoader('load_record_image');
            if ($recordPiInput.length > 0) {
                let containsImage = $recordPiInput.attr('data-contains-image');
                let recordPi = $recordPiInput.val();
                let oldPi = this.recordPi;
                this.recordPi = recordPi;
                //console.log("record pi is " + recordPi + " old pi is " + oldPi);
                if (!containsImage || containsImage.toLowerCase() == 'false') {
                    return Promise.resolve();
                } else if (this.recordPi && this.recordPi != oldPi) {
                    let manifestUrl = rootURL + '/api/v2/records/' + recordPi + '/manifest/';
                    this.showLoader('load_record_image');
                    //console.log("load ", manifestUrl);
                    return fetch(manifestUrl)
                        .then((response) => {
                            if (response.ok) return response.json();
                            else throw response.json();
                        })
                        .then((manifest) => {
                            const configuredMode = $recordPiInput.attr('data-image-mode');
                            const imageAccessAllowed = $recordPiInput.attr('data-image-access') !== 'false';
                            const mode = this.resolveImageMode(manifest, configuredMode, imageAccessAllowed);
                            if (mode === 'SINGLE_IMAGE') {
                                this.showSingleImage(manifest, configuredMode === 'SINGLE_IMAGE' || configuredMode === 'PAGE_GALLERY');
                            } else {
                                this.showGallery(manifest, mode, $recordPiInput);
                            }
                        })
                        .catch((error) => {
                            console.log('error', error);
                            this.hideLoader('load_record_image');
                            error.then((e) => {
                                console.log("error loading record '" + recordPi + "'", e);
                                //viewer.notifications.error(e.message);
                            });
                        });
                }
            }
            return Promise.resolve();
        },

        /**
         * Picks how the images of the linked record are shown: the configured mode, or the single image where the record has too few pages or
         * structure elements for a gallery, or where the visitor may not see its pages.
         *
         * @param {object} manifest IIIF manifest of the linked record
         * @param {string} mode configured mode: SINGLE_IMAGE, STRUCTURE_GALLERY (also when missing) or PAGE_GALLERY
         * @param {boolean} [imageAccessAllowed=true] false if the visitor may not see the images of the record
         * @returns {string} the mode to show
         */
        resolveImageMode(manifest, mode, imageAccessAllowed = true) {
            if (mode === 'SINGLE_IMAGE') {
                return 'SINGLE_IMAGE';
            }
            if (mode === 'PAGE_GALLERY') {
                const pages = (manifest.items || []).filter((item) => item.type === 'Canvas');
                return imageAccessAllowed && pages.length > 1 ? 'PAGE_GALLERY' : 'SINGLE_IMAGE';
            }
            return (manifest.structures || []).length > 1 ? 'STRUCTURE_GALLERY' : 'SINGLE_IMAGE';
        },

        /**
         * @param {object} image IIIF image resource with an image service
         * @returns {{src: string, srcset: (string|undefined)}} sources of the image in several widths, or its own URL if it has no image service
         */
        getImageSources(image) {
            const service = [].concat(image.service || [])[0];
            if (!service) {
                return { src: viewerJS.iiif.getId(image), srcset: undefined };
            }
            const base = viewerJS.iiif.getId(service);
            const extension = image.format === 'image/png' ? 'png' : 'jpg';
            const url = (width) => `${base}/full/${width},/0/default.${extension}`;
            return { src: url(_singleImageDefaultWidth), srcset: _singleImageWidths.map((width) => `${url(width)} ${width}w`).join(', ') };
        },

        /**
         * Shows the representative image of the linked record, large or as the thumbnail it has been shown as so far. A large image that cannot be
         * loaded falls back to that thumbnail, and then to the thumbnail loader, which shows the access denied or not found image of the theme.
         *
         * @param {object} manifest IIIF manifest of the linked record
         * @param {boolean} large true for the large image
         */
        showSingleImage(manifest, large) {
            const thumbnail = [].concat(manifest.thumbnail || [])[0];
            const $image = $('.archives__object-image');
            if (!thumbnail) {
                this.hideLoader('load_record_image');
                $image.hide();
                return;
            }
            const $img = $image.find('img');
            $img.on('load', () => {
                this.hideLoader('load_record_image');
                $image.show();
                $('.archives__object-metadata').toggleClass('-singleImage', !large);
            });
            let handedToLoader = false;
            $img.on('error', () => {
                if ($img.attr('srcset')) {
                    $img.removeAttr('srcset sizes');
                    $img.attr('src', viewerJS.iiif.getId(thumbnail));
                    return;
                }
                if (large && !handedToLoader && viewerJS.thumbnailLoader) {
                    handedToLoader = true;
                    viewerJS.thumbnailLoader.loadImage($img[0], $img.attr('src'));
                    return;
                }
                this.hideLoader('load_record_image');
                $image.hide();
            });
            $image.toggleClass('-large', large);
            $img.attr('alt', viewerJS.iiif.getValue(manifest.label, currentLang) || '');
            if (large) {
                const sources = this.getImageSources(thumbnail);
                $img.attr('sizes', _singleImageSizes);
                $img.attr('srcset', sources.srcset);
                $img.attr('src', sources.src);
            } else {
                $img.attr('src', viewerJS.iiif.getId(thumbnail));
            }
        },

        /**
         * Shows the structure elements or all pages of the linked record as a thumbnail gallery; pages are rendered in batches while scrolling.
         *
         * @param {object} manifest IIIF manifest of the linked record
         * @param {string} mode STRUCTURE_GALLERY or PAGE_GALLERY
         * @param {object} $recordPiInput jQuery object of the input that carries the record data and the labels
         */
        showGallery(manifest, mode, $recordPiInput) {
            const pages = mode === 'PAGE_GALLERY';
            const $gallery = $('.archives__object-thumbnails');
            $gallery.toggleClass('-pages', pages);
            $gallery.attr('aria-label', $recordPiInput.attr('data-label-images'));
            riot.mount('.archives__object-thumbnails', 'thumbnails', {
                language: currentLang,
                type: pages ? 'items' : 'structures',
                source: manifest,
                imagesize: ',250',
                label: pages ? undefined : 'MD_SHELFMARK',
                batchsize: pages ? _pageBatchSize : undefined,
                index: -1,
                list: true,
                msg: pages ? { page: $recordPiInput.attr('data-label-page') } : undefined,
                onload: () => {
                    this.hideLoader('load_record_image');
                    this.refreshStickyWithChromeHack();
                },
                link: (canvas) => {
                    if (canvas.homepage && canvas.homepage.length > 0) {
                        return canvas.homepage[0].id.replace('/image/', '/fullscreen/');
                    } else {
                        return undefined;
                    }
                },
            });
        },

        showLoader: function (loader) {
            let $loader = $("[data-loader='" + loader + "']");
            if ($loader.length > 0) {
                $loader.show();
            }
        },

        hideLoader: function (loader) {
            let $loader = $("[data-loader='" + loader + "']");
            if ($loader.length > 0) {
                $loader.hide();
            }
        },

        initTextTree: function () {
            // toggle text-tree view from stairs to one line
            $('body').on('click', '.archives__text-tree', function () {
                $('.archives__text-tree').toggleClass('-showAsOneLine');
            });
        },

        initSearch: function () {
            /* Trigger for search */
            $('#archivesSearchTrigger').on('click', function () {
                $(this).toggleClass('-active');
                var isExpanded = $(this).hasClass('-active');
                $(this).attr('aria-expanded', isExpanded);

                if ($('.archives__search-input-wrapper').is(':visible')) {
                    $('.archives__search-input-wrapper').slideToggle('fast');

                    setTimeout(function () {
                        $('.archives__search-input').val('');
                        /* trigger empty search on click */
                        $('.archives__search-submit-button').click();
                    }, 200);
                } else {
                    $('.archives__search-input-wrapper').slideToggle('fast');
                    $('.archives__search-input').focus();
                }
            });

            /* check search field for input value and show clear button */
            if (!$('.archives__search-input').val() == '') {
                $('.archives__search-clear').show();
            }
            $('body').on('click', '.archives__search-clear', function () {
                /* clear value on click*/
                $('.archives__search-input').val('');
                /* trigger empty search on click */
                $('.archives__search-submit-button').click();
            });

            // auto submit search after typing
            let timeSearchInputField = 0;

            $('body').on('input', '.archives__search-input', function () {
                // Reset the timer while still typing
                clearTimeout(timeSearchInputField);

                timeSearchInputField = setTimeout(function () {
                    // submit search query
                    $('.archives__search-submit-button').click();
                }, 1300);
            });
        },

        /**
         * In chome with small window size (1440x900) hcSticky breaks on ajax reload if the page is scrolled
         * all the way to the button. To prevent this we quickly scroll to the top, refresh hcSticky and then scroll back down.
         * The scolling appears to be invisible to the user, probably because it is reset before actually being carried out
         * Where the columns are stacked, hcSticky is off and the jump is skipped: it would stop a touch scroll while the page gallery loads more pages.
         */
        refreshStickyWithChromeHack: function () {
            if (window.matchMedia && window.matchMedia(`(max-width: ${_stackedLayoutMaxWidth}px)`).matches) {
                this.refreshHcSticky();
                return;
            }
            let currentScrollPosition = $('html').scrollTop();
            $('html').scrollTop(0);
            this.refreshHcSticky();
            if (currentScrollPosition) {
                $('html').scrollTop(currentScrollPosition);
            }
        },

        refreshHcSticky: function () {
            if (_debug) console.log('update hc sticky');
            // $('.archives__left-side, .archives__right-side').hcSticky('refresh');
            $('.archives__left-side, .archives__right-side').hcSticky('update', {
                stickTo: $('.archives__wrapper')[0],
                top: 20,
                bottom: 20,
                responsive: {
                    992: {
                        disable: true,
                    },
                },
            });
            this.observeStickyElements();
        },

        /**
         * In chome with small window size (1440x900) hcSticky breaks on page load if the view was previously scrolled
         * all the way to the bottom. To prevent this we scroll 5 px up before refreshing hcSticky.
         * The scolling appears to be invisible to the user, probably because it is reset before actually being carried out
         */
        initHcStickyWithChromeHack: function () {
            let currentScrollPosition = $('html').scrollTop();
            $('html').scrollTop(currentScrollPosition - 5);
            this.initHcSticky();
        },

        initHcSticky: function () {
            if (_debug) console.log('init hc sticky');

            // Sticky right side of archives view
            $('.archives__right-side').hcSticky({
                stickTo: $('.archives__wrapper')[0],
                top: 20,
                bottom: 20,
                responsive: {
                    992: {
                        disable: true,
                    },
                },
            });

            // Sticky left side of archives view
            $('.archives__left-side').hcSticky({
                stickTo: $('.archives__wrapper')[0],
                top: 80,
                bottom: 20,
                responsive: {
                    992: {
                        disable: true,
                    },
                },
            });
        },

        /**
         * Watches the height of both sticky columns and refreshes hcSticky whenever it changes.
         * hcSticky caches the element height on init/refresh; if content grows or shrinks afterwards
         * (lazy loaded thumbnails, expanded/collapsed tree entries, ajax updates inside the columns)
         * the cached values are stale and scrolling breaks. ResizeObserver is used so the refresh also
         * fires for changes that happen outside of the jsf ajax lifecycle.
         */
        initStickyResizeObserver: function () {
            if (typeof ResizeObserver === 'undefined') {
                if (_debug) console.log('ResizeObserver not supported, skipping sticky resize observer');
                return;
            }

            if (this._stickyResizeObserver) {
                this._stickyResizeObserver.disconnect();
            }

            let lastHeights = new WeakMap();
            let refreshTimeout = 0;

            this._stickyResizeObserver = new ResizeObserver((entries) => {
                let heightChanged = false;

                for (let entry of entries) {
                    let newHeight = Math.round(entry.contentRect.height);
                    let oldHeight = lastHeights.get(entry.target);
                    // first callback after observe() only records the initial height
                    if (oldHeight !== undefined && Math.abs(oldHeight - newHeight) > 1) {
                        heightChanged = true;
                    }
                    lastHeights.set(entry.target, newHeight);
                }

                // ignore pure width changes (hcSticky sets width inline on refresh, this must not trigger a loop)
                if (!heightChanged) {
                    return;
                }

                clearTimeout(refreshTimeout);
                refreshTimeout = setTimeout(() => {
                    if (_debug) console.log('sticky column height changed, refreshing hcSticky');
                    this.refreshStickyWithChromeHack();
                }, 100);
            });

            this.observeStickyElements();
        },

        /**
         * (Re)attaches the resize observer to the current sticky columns. Can be called again after
         * ajax updates that replace the column elements themselves.
         */
        observeStickyElements: function () {
            if (!this._stickyResizeObserver) {
                return;
            }
            $('.archives__left-side, .archives__right-side').each((i, el) => {
                this._stickyResizeObserver.observe(el);
            });
        },

        setLocation: function (element) {
            if (_debug) console.log(' clicked data-select-entry', element);
            let select = $(element).attr('data-select-entry');
            let url = window.location.origin + window.location.pathname;
            if (select) {
                url += '?selected=' + select + '#selected';
            }
            if (_debug) console.log('set url ', url);
            window.history.pushState({}, '', url);
            //Call the commandscript "updateUrl" in archivesTreeView.xhtml to trigger an ajax call
            //and update the page url to show the selected record
            updateUrl();
        },
    };

    return viewer;
})(viewerJS || {}, jQuery);

// CommonJS export for Jest. No-op in the browser where `module` is undefined.
if (typeof module !== 'undefined' && module.exports) {
    module.exports = viewerJS;
}
