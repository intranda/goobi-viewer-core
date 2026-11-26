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
 * Javascript container for a leaflet map and a number of featureGroups to be displayed on that map
 * GeoJson coordinates are always [lng, lat]
 *
 * @version 3.4.0
 * @module viewerJS.geoMap
 * @requires jQuery
 */

var viewerJS = (function (viewer) {
    'use strict';

    //ifndef
    if (viewer.GeoMap) {
        return;
    }

    // default variables
    var _debug = false;

    var _defaults = {
        mapId: 'geomap',
        layers: [],
        minZoom: 1,
        maxZoom: 19,
        initialView: {
            zoom: 5,
            center: [11.073397, 49.451993], //long, lat
        },
        maxBoundsViscosity: 0.0,
        tilesource: 'mapbox',
        mapBoxToken: undefined,
        language: 'de',
        fixed: false,
        heatmap: true,
    };

    viewer.GeoMap = function (config) {
        if (typeof L == 'undefined') {
            throw 'leaflet.js is not loaded';
        }
        this.config = $.extend(true, {}, _defaults, config);
        if (_debug) {
            console.log('load GeoMap with config ', this.config);
        }

        viewer.GeoMap.maps.set(this.config.mapId, this);

        this.layers = [];
        this.initialized = false;

        this.onMapRightclick = new rxjs.Subject();
        this.onMapClick = new rxjs.Subject();
        this.onMapMove = new rxjs.Subject();
        this.onActiveLayerChange = new rxjs.Subject();
        this.onInitialized = new Promise((resolve, reject) => {
            this.resolveInitialization = resolve;
            this.rejectInitialization = reject;
        });

        this.config.layers.forEach((layer) => this.addFeatureGroup(layer, layer.features));

        viewer.GeoMap.allMaps.push(this);
    };

    viewer.GeoMap.maps = new Map();

    const _accessibilityKeys = ['maps__map', 'maps__zoom_in', 'maps__zoom_out', 'maps__marker', 'maps__popup_close'];

    /**
     * Makes an interactive map usable without gestures and names it: zoom buttons, the map as a named application and a default name for
     * markers without a title. A fixed map takes no input and stays as it is. The names arrive once the translations are loaded.
     */
    viewer.GeoMap.prototype.initAccessibility = function () {
        if (this.config.fixed) {
            return;
        }
        const container = this.map.getContainer();
        container.setAttribute('role', 'application');
        this.zoomControl = L.control.zoom().addTo(this.map);
        this.map.on('layeradd', (event) => this.nameUnnamedMarker(event.layer));
        this.map.on('popupopen', (event) => this.namePopupClose(event.popup));
        this.whenTranslatorReady()
            .then(() => viewer.translator.addTranslations(_accessibilityKeys))
            .then(() => {
                const translate = (key) => viewer.translator.translate(key);
                container.setAttribute('aria-label', translate('maps__map'));
                [
                    [this.zoomControl._zoomInButton, 'maps__zoom_in'],
                    [this.zoomControl._zoomOutButton, 'maps__zoom_out'],
                ].forEach(([button, key]) => {
                    button.setAttribute('title', translate(key));
                    button.setAttribute('aria-label', translate(key));
                });
                this.markerLabel = translate('maps__marker');
                this.popupCloseLabel = translate('maps__popup_close');
                container.querySelectorAll('.leaflet-marker-icon[data-default-name]').forEach((icon) => icon.setAttribute('aria-label', this.markerLabel));
            });
    };

    /**
     * Names a marker that reaches the map without a name or text, whichever layer created it.
     *
     * @param {object} layer Leaflet layer that has been added to the map
     */
    viewer.GeoMap.prototype.nameUnnamedMarker = function (layer) {
        const icon = layer.getElement?.();
        const unnamed = icon?.classList.contains('leaflet-marker-icon') && !_isEditHandle(layer);
        if (!unnamed || icon.hasAttribute('aria-label') || icon.textContent.trim()) {
            return;
        }
        icon.setAttribute('aria-label', this.markerLabel || 'Marker');
        icon.setAttribute('data-default-name', '');
    };

    /**
     * Names the close button of a popup in the language of the page; Leaflet ships the name in English only.
     *
     * @param {object} popup Leaflet popup that has been opened
     */
    viewer.GeoMap.prototype.namePopupClose = function (popup) {
        const button = popup?.getElement?.()?.querySelector('.leaflet-popup-close-button');
        if (button && this.popupCloseLabel) {
            button.setAttribute('aria-label', this.popupCloseLabel);
        }
    };

    /**
     * @returns {Promise} resolves once the translator of the page exists. Until the viewer is initialized, `viewer.translator` is
     *          still the constructor, and maps may be built before that.
     */
    viewer.GeoMap.prototype.whenTranslatorReady = function () {
        if (typeof viewer.translator === 'object') {
            return Promise.resolve();
        }
        return new Promise((resolve) => viewer.initialized.subscribe({ complete: resolve }));
    };

    const _editHandleKeys = {
        move: 'maps__edit_move',
        corner: 'maps__edit_corner',
        radius: 'maps__edit_radius',
        vertex: 'maps__edit_vertex',
        newVertex: 'maps__edit_new_vertex',
    };
    const _editHandleDirections = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
    const _editHandleStep = 10;
    const _editHandleLargeStep = 50;

    /**
     * @param {object} layer Leaflet layer
     * @returns {boolean} true for a handle that changes a drawn shape. The points set while a polygon is drawn look alike but cannot be dragged.
     */
    function _isEditHandle(layer) {
        return Boolean(layer.options?.draggable && layer.getElement?.()?.classList.contains('leaflet-editing-icon'));
    }

    /**
     * Lets the keyboard change drawn shapes: the arrow keys move the focused edit handle, with Shift in larger steps, and Delete removes
     * a polygon point. The handles get a name and a hint. Leaflet.draw receives the same events as from a pointer, so the shape and its
     * edit events follow.
     */
    viewer.GeoMap.prototype.enableKeyboardEditing = function () {
        const nameAll = () => this.map.eachLayer((layer) => this.nameEditHandle(layer));
        this.map.getContainer().addEventListener('keydown', (event) => this.onEditHandleKey(event));
        this.map.on('layeradd', (event) => this.nameEditHandle(event.layer));
        this.map.on('draw:editvertex', nameAll);
        this.whenTranslatorReady()
            .then(() => viewer.translator.addTranslations([...Object.values(_editHandleKeys), 'maps__edit_hint', 'maps__edit_hint_vertex']))
            .then(nameAll);
    };

    /**
     * @param {KeyboardEvent} event keydown event from inside the map
     */
    viewer.GeoMap.prototype.onEditHandleKey = function (event) {
        const handle = event.altKey || event.ctrlKey || event.metaKey ? null : this.editHandleAt(event.target);
        if (!handle) {
            return;
        }
        const direction = _editHandleDirections[event.key];
        const isVertex = handle._index !== undefined;
        if (direction) {
            const step = event.shiftKey ? _editHandleLargeStep : _editHandleStep;
            this.moveEditHandle(handle, direction[0] * step, direction[1] * step);
        } else if (isVertex && (event.key === 'Delete' || event.key === 'Backspace')) {
            this.removeEditVertex(handle);
        } else if (!isVertex || (event.key !== 'Enter' && event.key !== ' ')) {
            return;
        }
        event.preventDefault();
        event.stopPropagation();
    };

    /**
     * Removes a polygon point the way a click on it does and hands the focus to the neighbouring point. Leaflet.draw keeps the point if
     * the shape would lose its area.
     *
     * @param {object} handle Leaflet.draw edit marker of a polygon point
     */
    viewer.GeoMap.prototype.removeEditVertex = function (handle) {
        const neighbour = handle._prev || handle._next;
        handle.fire('click');
        if (!handle._map) {
            neighbour?.getElement()?.focus();
        }
    };

    /**
     * @param {Element} element element that has the focus
     * @returns {object|null} the Leaflet.draw edit marker shown by the element
     */
    viewer.GeoMap.prototype.editHandleAt = function (element) {
        if (!element?.classList?.contains('leaflet-editing-icon')) {
            return null;
        }
        let handle = null;
        this.map.eachLayer((layer) => {
            if (layer.getElement?.() === element && _isEditHandle(layer)) {
                handle = layer;
            }
        });
        return handle;
    };

    /**
     * Moves an edit handle by screen pixels the way a pointer drag does.
     *
     * @param {object} handle Leaflet.draw edit marker
     * @param {number} dx horizontal offset in pixels
     * @param {number} dy vertical offset in pixels
     */
    viewer.GeoMap.prototype.moveEditHandle = function (handle, dx, dy) {
        const point = this.map.latLngToContainerPoint(handle.getLatLng()).add([dx, dy]);
        handle.fire('dragstart');
        handle.setLatLng(this.map.containerPointToLatLng(point));
        handle.fire('drag');
        handle.fire('dragend');
    };

    /**
     * Names an edit handle after what it changes: the whole shape, a corner, the radius, a point or a new point between two points.
     *
     * @param {object} layer Leaflet layer that may be an edit marker
     */
    viewer.GeoMap.prototype.nameEditHandle = function (layer) {
        if (!_isEditHandle(layer) || typeof viewer.translator !== 'object') {
            return;
        }
        const icon = layer.getElement();
        let kind = layer._index === undefined ? 'newVertex' : 'vertex';
        if (icon.classList.contains('leaflet-edit-move')) {
            kind = 'move';
        } else if (icon.classList.contains('leaflet-edit-resize')) {
            kind = layer._cornerIndex === undefined ? 'radius' : 'corner';
        }
        icon.setAttribute('aria-label', viewer.translator.translate(_editHandleKeys[kind]));
        icon.setAttribute('title', viewer.translator.translate(kind === 'vertex' ? 'maps__edit_hint_vertex' : 'maps__edit_hint'));
    };

    viewer.GeoMap.prototype.init = function (view) {
        if (_debug) console.log('init geomap with', view);

        if (this.map) {
            this.map.remove();
        }
        //init mapBox config. If no config object is set in viewerJS, only get token from viewerJS
        //if that doesn't exists, don't create mapBox config
        if (!this.config.mapBox && viewerJS.getMapBoxToken()) {
            if (viewerJS.mapBoxConfig) {
                this.config.mapBox = viewerJS.mapBoxConfig;
            } else {
                this.config.mapBox = {
                    token: viewerJS.getMapBoxToken(),
                };
            }
        }
        if (this.config.mapBox && !this.config.mapBox.user) {
            this.config.mapBox.user = 'mapbox';
        }
        if (this.config.mapBox && !this.config.mapBox.styleId) {
            this.config.mapBox.styleId = 'streets-v11';
        }

        if (_debug) {
            console.log('init GeoMap with config ', this.config);
        }

        this.map = new L.Map(this.config.element ? this.config.element : this.config.mapId, {
            zoomControl: false,
            doubleClickZoom: !this.config.fixed,
            scrollWheelZoom: !this.config.fixed,
            dragging: !this.config.fixed,
            keyboard: !this.config.fixed,
            maxBoundsViscosity: this.config.maxBoundsViscosity,
            // Fix desktop safari browsers:
            // disabling the tap option shows popups when clicking on geoMap markers in safari
            // it should however be set to true when a mobile version of Safari is used
            tap: viewer.iOS() ? true : false,
        });
        this.htmlElement = this.map._container;
        this.initAccessibility();

        this.map.whenReady((e) => {
            this.resolveInitialization(this);
            this.initialized = true;
            if (this.config.search?.loader) {
                //hide any active loaders on the map. These may still be visible when navigating back after a feature click
                $(this.config.search.loader).hide();
            }
        });
        if (this.config.tilesource.toLowerCase() == 'mapbox' && this.config.mapBox) {
            let url = 'https://api.mapbox.com/styles/v1/{1}/{2}/tiles/{z}/{x}/{y}?access_token={3}'
                .replace('{1}', this.config.mapBox.user)
                .replace('{2}', this.config.mapBox.styleId)
                .replace('{3}', this.config.mapBox.token);
            var mapbox = new L.TileLayer(url, {
                tileSize: 512,
                zoomOffset: -1,
                minZoom: this.config.minZoom,
                maxZoom: this.config.maxZoom,
                attribution: '© <a href="https://apps.mapbox.com/feedback/">Mapbox</a> © <a href="http://www.openstreetmap.org/copyright">OpenStreetMap</a>',
            });
            if (_debug) {
                console.log('Add mapbox layer');
            }
            this.map.addLayer(mapbox);
        } else {
            var osm = new L.TileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
                minZoom: this.config.minZoom,
                maxZoom: this.config.maxZoom,
                attribution: 'Map data &copy; <a href="https://openstreetmap.org">OpenStreetMap</a> contributors',
            });
            if (_debug) {
                console.log('add openStreatMap layer');
            }
            this.map.addLayer(osm);
        }

        //this.setView(this.config.initialView);

        //init map events
        rxjs.fromEvent(this.map, 'moveend')
            .pipe(rxjs.operators.map((e) => this.getView()))
            .subscribe(this.onMapMove);
        rxjs.fromEvent(this.map, 'contextmenu')
            .pipe(rxjs.operators.map((e) => this.layers[0].createGeoJson(e.latlng, this.map.getZoom(), this.map.getCenter())))
            .subscribe(this.onMapRightclick);
        rxjs.fromEvent(this.map, 'click')
            .pipe(rxjs.operators.map((e) => this.layers[0].createGeoJson(e.latlng, this.map.getZoom(), this.map.getCenter())))
            .subscribe(this.onMapClick);

        let allFeatures = this.config.layers
            .map((layer) => layer.features)
            .flat()
            .filter((f) => f != undefined);
        if (allFeatures && allFeatures.length > 0) {
            this.setViewToFeatures(allFeatures, true);
        } else if (view) {
            this.setView(view);
        }

        return this.onInitialized;
    };

    viewer.GeoMap.prototype.addFeatureGroup = function (featureGroupConfig, features) {
        if (!featureGroupConfig.language) {
            featureGroupConfig.language = this.config.language;
        }
        let featureGroup = new viewer.GeoMap.featureGroup(this, featureGroupConfig);
        this.layers.push(featureGroup);
        if (this.initialized) {
            featureGroup.init(features, false);
        } else {
            this.onInitialized.then(() => featureGroup.init(features, false));
        }
        return featureGroup;
    };

    viewer.GeoMap.prototype.initGeocoder = function (element, config) {
        if (this.config.mapBox && this.config.mapBox.token) {
            config = $.extend(config ? config : {}, {
                accessToken: this.config.mapBox.token,
                mapboxgl: mapboxgl,
            });
            if (_debug) console.log('init geocoder with config', config);
            this.geocoder = new MapboxGeocoder(config);
            this.geocoder.addTo(element);
            this.geocoder.on('result', (event) => {
                //console.log("geocoder result",  event.result, event.result.center, event.result.place_type, event.result.place_name);

                if (event.result.bbox) {
                    let p1 = new L.latLng(event.result.bbox[1], event.result.bbox[0]);
                    let p2 = new L.latLng(event.result.bbox[3], event.result.bbox[2]);
                    let bounds = new L.latLngBounds(p1, p2);
                    this.map.fitBounds(bounds);
                } else {
                    let view = {
                        zoom: this.config.maxZoom,
                        center: event.result.center,
                    };
                    this.setView(view);
                }
            });
        } else {
            console.warn('Cannot initialize geocoder: No mapbox token');
        }
    };

    /**
     * Center must be an array containing longitude andlatitude as numbers - in that order
     * zoom must be a number
     */
    viewer.GeoMap.prototype.setView = function (view, panning) {
        if (_debug) {
            console.log('set view to ', view);
        }
        this.view = view;
        if (!view) {
            return;
        } else if (typeof view === 'string') {
            view = JSON.parse(view);
        }
        view.zoom = view.zoom == undefined || Number.isNaN(view.zoom) ? 1 : Math.max(view.zoom, 1);
        if (view.center) {
            let center = L.latLng(view.center[1], view.center[0]);
            if (view.zoom) {
                this.map.setView(center, view.zoom, { animate: panning });
            } else {
                this.map.panTo(center, { animate: panning });
            }
        } else if (view.zoom) {
            this.map.setZoom(view.zoom);
        }
    };

    viewer.GeoMap.prototype.getView = function () {
        let zoom = this.map.getZoom();
        let center = this.map.getCenter();
        return {
            zoom: zoom,
            center: [center.lng, center.lat],
        };
    };

    viewer.GeoMap.prototype.getViewAroundFeatures = function (features, defaultZoom, zoomPadding) {
        if (!defaultZoom) {
            defaultZoom = this.map.getZoom();
        }
        if (!zoomPadding) {
            zoomPadding = 0.2;
        }
        if (!features || features.length == 0) {
            return undefined;
        } else {
            if (_debug) {
                console.log('view around ', features);
            }
            let bounds = L.latLngBounds();
            features.map((f) => L.geoJson(f).getBounds()).forEach((b) => bounds.extend(b));
            let center = bounds.getCenter();
            let diameter = this.getDiameter(bounds);
            return {
                zoom: diameter > 0 ? Math.max(1, this.map.getBoundsZoom(bounds.pad(zoomPadding))) : defaultZoom,
                center: [center.lng, center.lat],
            };
        }
    };

    viewer.GeoMap.prototype.setViewToFeatures = function (features, setViewToHighlighted, zoom) {
        if (features && features.length > 0) {
            if (!zoom) {
                zoom = this.view ? this.zoom : this.config.initialView.zoom;
            }
            let highlightedFeatures = features.filter((f) => f?.properties?.highlighted);
            //console.log(" highlightedFeatures", highlightedFeatures);
            if (setViewToHighlighted && highlightedFeatures.length > 0) {
                let viewAroundFeatures = this.getViewAroundFeatures(highlightedFeatures, zoom, 0.5);
                this.setView(viewAroundFeatures);
            } else {
                let viewAroundFeatures = this.getViewAroundFeatures(features, zoom);
                this.setView(viewAroundFeatures);
            }
        }
    };

    viewer.GeoMap.prototype.getZoom = function () {
        return this.map.getZoom();
    };

    viewer.GeoMap.prototype.close = function () {
        this.onMapClick.complete();
        this.layers.forEach((l) => l.close());
        this.onMapMove.complete();
        if (this.map) {
            this.map.remove();
        }
    };

    viewer.GeoMap.prototype.setActiveLayers = function (groups) {
        this.layers.forEach((layer) => {
            if (groups.includes(layer)) {
                layer.active = true;
                layer.showMarkers();
            } else {
                layer.active = false;
                layer.hideMarkers();
            }
        });
        this.onActiveLayerChange.next(this.getActiveLayers());
    };

    viewer.GeoMap.prototype.getActiveLayers = function () {
        return this.layers.filter((l) => l.active !== false);
    };

    //static methods to get all loaded maps
    viewer.GeoMap.allMaps = [];

    return viewer;
})(viewerJS || {}, jQuery);
