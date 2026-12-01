<geoMapSearch>

<yield>

<div class="geo-map__wrapper">
	<div ref="geocoder" class="geocoder"/>
	<div class="geo-map__buttons-wrapper">
	</div>
	<div ref="map" class="geo-map">
	</div>
</div>


<script>

this.on("mount", function() {
  // console.log("mapsearch ", this.opts);
	this.geoMap = this.initMap();
	this.drawLayer = this.initDrawLayer(this.geoMap);
    if(this.opts.area) {
    	this.initArea(this.drawLayer, this.opts.area);
    } 
	if(!this.opts.inactive) { 
	    this.initGeocoder(this.geoMap);
	    this.drawnItems = this.initMapDraw(this.geoMap, this.drawLayer);
	}
 	this.hitsLayer = this.initHitsLayer(this.geoMap);
	if(this.opts.toggleFeatures) {   
		this.initToggleLayer(this.geoMap, this.hitsLayer, this.opts.toggleFeatures);
	}
// 	if(this.opts.hitsLayer.heatmap?.enabled) {	    
// 		this.heatmap = this.initHeatmap(this.hitsLayer)
// 	}
}); 

initMap() {
    //console.log("initializing geomap for search", this.refs.map);
    let geoMap = new viewerJS.GeoMap({
        element : this.refs.map, 
        language: viewerJS.translator.language,
        fixed: this.opts.inactive ? true : false,
        layer: this.opts.hitsLayer
    })
    let initialView = {
        zoom: 5,
        center: [11.073397, 49.451993] //long, lat
    };
    geoMap.init(initialView, this.opts.features);
    return geoMap;
}

initDrawLayer(map) {
    let drawLayer = new viewerJS.GeoMap.featureGroup(map, {
   	    style : this.opts.areaLayer.style
    });
	return drawLayer;
}

initGeocoder(map) {
	let geocoderConfig = {};
	if(this.opts.search_placeholder) {
		geocoderConfig.placeholder = this.opts.search_placeholder
	}
	if(this.opts.search_enabled) {            
   		map.initGeocoder(this.refs.geocoder, geocoderConfig);
	} 
}
    
initToggleLayer(geoMap, layer, button) {
	let ToggleFeaturesControl = L.Control.extend({
	    options: {
	        position: "topleft"
	    },
	    onAdd: function(map) {
	        L.DomEvent.on(button, "dblclick" , (e) => {
	            L.DomEvent.stopPropagation(e);
	            e.stopPropagation();
	            return false;
	        });
	        L.DomEvent.on(button, "click" , (e) => {
	            layer.setVisible(!layer.isVisible());
	            L.DomEvent.stopPropagation(e);
	            e.stopPropagation();
	            return false;
	        });
	        return button;
	    }.bind(this),
	    onRemove: function(map) {
	        
	    }
	})
	let control = new ToggleFeaturesControl();
	geoMap.map.addControl(control);
}
 
initArea(layer, shape) {
	if(viewerJS.isString(shape)) {
        try {                
        	shape = JSON.parse(shape);
        } catch(e) {
            console.error("Unable to draw geomap area ", this.opts.area, ": cannot parse json");
        }
    }

    let feature = undefined;
    switch(shape.type) {
        case "polygon":
            feature = layer.drawPolygon(shape.vertices, true);
            break;
        case "circle":
            feature = layer.drawCircle(shape.center, shape.radius, true);
            break;
        case "rectangle":
            feature = layer.drawRectangle([shape.vertices[0], shape.vertices[2]], true);
            break;
    }
    this.onLayerDrawn({layer: feature});
} 

/**
 * Names the draw tools and their hints in the language of the page; leaflet.draw ships them in English only.
 * @param {Element} container - the map element holding the draw toolbar
 */
translateDrawTools(container) {
    let shapes = ["polygon", "rectangle", "circle"];
    let keys = shapes.map(shape => "maps__draw_" + shape).concat(["maps__draw_hint_start", "maps__draw_hint_polygon_start", "maps__draw_hint_polygon_next", "maps__draw_hint_polygon_end", "maps__draw_hint_release", "maps__draw_finish", "maps__draw_undo", "maps__search_in_view", "cancel"]);
    viewerJS.translator.addTranslations(keys).then(() => {
        let translate = key => viewerJS.translator.translate(key);
        if(this.viewAreaButton) {
            this.viewAreaButton.setAttribute("title", translate("maps__search_in_view"));
            this.viewAreaButton.setAttribute("aria-label", translate("maps__search_in_view"));
        }
        shapes.forEach(shape => {
            let button = container.querySelector(".leaflet-draw-draw-" + shape);
            if(button) {
                button.setAttribute("title", translate("maps__draw_" + shape));
                let hidden = button.querySelector(".sr-only");
                if(hidden) {
                    hidden.textContent = translate("maps__draw_" + shape);
                }
            }
        });
        let local = L.drawLocal.draw;
        local.toolbar.actions.title = local.toolbar.actions.text = translate("cancel");
        local.toolbar.finish.title = local.toolbar.finish.text = translate("maps__draw_finish");
        local.toolbar.undo.title = local.toolbar.undo.text = translate("maps__draw_undo");
        local.handlers.circle.tooltip.start = local.handlers.rectangle.tooltip.start = translate("maps__draw_hint_start");
        local.handlers.simpleshape.tooltip.end = translate("maps__draw_hint_release");
        local.handlers.polygon.tooltip.start = translate("maps__draw_hint_polygon_start");
        let modes = this.drawControl?._toolbars?.draw?._modes || {};
        ["rectangle", "circle"].forEach(shape => {
            let handler = modes[shape]?.handler;
            if(handler) {
                handler._initialLabelText = translate("maps__draw_hint_start");
                handler._endLabelText = translate("maps__draw_hint_release");
            }
        });
        local.handlers.polygon.tooltip.cont = translate("maps__draw_hint_polygon_next");
        local.handlers.polygon.tooltip.end = translate("maps__draw_hint_polygon_end");
    });
}

initMapDraw(geomap, drawLayer) {
    //console.log("init map draw");
    let drawnItems = new L.FeatureGroup();
    //this.drawnItems = this.drawLayer.locations;
    geomap.map.addLayer(drawnItems);
    let drawControl = new L.Control.Draw({
        edit: {
            featureGroup: drawnItems,
            edit: false,
            remove: false
        },
        draw: {
            polyline: false,
            marker: false,
            circlemarker: false
        }
    });
    drawControl.setDrawingOptions({
        rectangle: {
        	shapeOptions: drawLayer.config.style
        },
        circle: {
        	shapeOptions: drawLayer.config.style
        },
        polygon: {
        	shapeOptions: drawLayer.config.style
        }
    });
    
    geomap.map.addControl(drawControl);
    this.drawControl = drawControl;
    geomap.enableKeyboardEditing();
    this.initViewAreaControl(geomap);
    this.translateDrawTools(geomap.map.getContainer());
    //console.log("initialized map draw", this.drawControl);
    
    let edited = new rxjs.Subject();
    edited.pipe(rxjs.operators.debounceTime(300)).subscribe(e => this.onLayerEdited(e));
    geomap.map.on(L.Draw.Event.EDITMOVE, e => edited.next(e));
    geomap.map.on(L.Draw.Event.EDITRESIZE, e => edited.next(e));
    geomap.map.on(L.Draw.Event.EDITVERTEX, e => edited.next(e));

    let deleted = new rxjs.Subject();
    deleted.subscribe(e => this.onLayerDeleted(e));
    geomap.map.on(L.Draw.Event.DELETED, e => deleted.next(e));
    geomap.map.on(L.Draw.Event.DRAWSTART, e => deleted.next(e));
    
    geomap.map.on(L.Draw.Event.CREATED, (e) => this.onLayerDrawn(e));

    if(this.opts.reset_button) {
        $(this.opts.reset_button).on("click",  e => deleted.next(e));
    }
    return drawnItems;
}

/**
 * Adds a button below the draw tools that takes the visible map section as search area. The map moves and zooms with the keyboard,
 * so this sets an area without drawing with a pointer.
 * @param {viewerJS.GeoMap} geomap - the map of this search
 */
initViewAreaControl(geomap) {
    let control = L.control({position: "topleft"});
    control.onAdd = () => {
        let bar = L.DomUtil.create("div", "leaflet-bar geo-map__view-area");
        this.viewAreaButton = L.DomUtil.create("a", "geo-map__view-area-button", bar);
        this.viewAreaButton.href = "#";
        this.viewAreaButton.setAttribute("role", "button");
        L.DomEvent.disableClickPropagation(bar);
        L.DomEvent.on(this.viewAreaButton, "click", event => {
            L.DomEvent.preventDefault(event);
            this.searchInMapView();
        });
        return bar;
    };
    control.addTo(geomap.map);
}

/**
 * Replaces the search area with a rectangle just inside the visible map section.
 */
searchInMapView() {
    this.onLayerDeleted();
    let bounds = this.geoMap.map.getBounds().pad(-0.05);
    this.onLayerDrawn({layer: new L.Rectangle(bounds, this.drawLayer.config.style)});
}

onLayerDeleted(e) {
    if(this.searchLayer) {
        if(this.drawnItems) {
        	this.drawnItems.removeLayer(this.searchLayer);
        }
        this.searchLayer.remove();
        this.searchLayer = undefined;
    }
    this.notifyFeatureSet(undefined);
}

onLayerEdited(e) {
    //console.log("layer edited ", e);
    if(e.layer) {        
    	this.searchLayer = e.layer;
    } else if(e.poly) {
        this.searchLayer = e.poly;
    } else {
        logger.warn("Called layer edited event with no given layer ", e);
        return;
    }
	this.setSearchArea(this.searchLayer);
}

onLayerDrawn(e) {
    if(e.layer) {        
	    this.searchLayer = e.layer;
		if(this.drawnItems) {
	    	this.drawnItems.addLayer(e.layer);
		}
		this.searchLayer.editing.enable();
		this.setSearchArea(this.searchLayer);
    }
}

setSearchArea(layer) {
    //console.log("set search area", layer);
    let type = this.getType(layer);
    switch(type) {
        case "polygon":
        case "rectangle":
            let origLayer = L.polygon(layer.getLatLngs());
            let wrappedCenter = this.geoMap.map.wrapLatLng(layer.getCenter());
            let distance = layer.getCenter().lng - wrappedCenter.lng;
            //console.log("distance ", wrappedCenter.lng, layer.getCenter().lng, distance);
	        let vertices = [...layer.getLatLngs()[0]].map(p => L.latLng(p.lat, p.lng-distance)).map(p => this.geoMap.normalizePoint(p));
            //console.log("moved ", origLayer, " by ", distance, " from ", layer.getLatLngs()[0], " to ", vertices);
	        if(vertices[0] != vertices[vertices.length-1]) {	            
	        	vertices.push(vertices[0]);
	        }
	        //console.log("drew feature ", vertices);
	        this.notifyFeatureSet({
	           type : type,
	           vertices: vertices.map(p => [p.lat, p.lng])
	        })
	        break;
        case "circle":
            let bounds = this.geoMap.map.wrapLatLngBounds(layer.getBounds());
            let center = this.geoMap.map.wrapLatLng(layer.getLatLng());
            let circumgon = this.createCircumgon(bounds.getCenter(), bounds.getSouthWest(), bounds.getSouthWest(), 16);
            let diameterM = bounds.getSouthWest().distanceTo(bounds.getNorthWest());
            this.notifyFeatureSet({
                type : "circle",
                vertices: circumgon.map(p => this.geoMap.normalizePoint(p)).map(p => [p.lat, p.lng]),
                center: center,
            	radius: layer.getRadius()
            })
            break;
    }
}

createCircumgon(center, sw, ne, numVertices) {
    //console.log("create circumgon ", center, sw, ne, numVertices);
    let lSW = this.geoMap.map.latLngToLayerPoint(sw);
    let lNE = this.geoMap.map.latLngToLayerPoint(ne);
    let lCenter = this.geoMap.map.latLngToLayerPoint(center);
    //console.log("layer points ", lSW, lNE, lCenter);
    let radius = Math.abs(lCenter.x - lSW.x);
    //console.log("radius ", radius);
    let points = [];
    for(let i = 0; i < numVertices; i++) {
        let x = lCenter.x + radius *  Math.cos(2*Math.PI*i/numVertices);
        let y = lCenter.y + radius *  Math.sin(2*Math.PI*i/numVertices);
        points.push([x,y]);
    }
    points.push(points[0]);
    let geoPoints = points.map(p => this.geoMap.map.layerPointToLatLng(p));
    return geoPoints;
}

notifyFeatureSet(feature) {
    //console.log("Set feature ", feature);
    if(this.opts.onFeatureSelect) {
        this.opts.onFeatureSelect(feature);
    }

}

buildSearchString(vertices) {
    let string = "WKT_COORDS:\"IsWithin(POLYGON((";
    string += vertices.map(v => v[1] + " " + v[0]).join(", ");
    string += "))) distErrPct=0\"";
    return string;
}

getType(layer) {
    if(layer.getRadius) {
        return "circle";
    } else if(layer.setBounds) {
        return "rectangle";
    } else if(layer.getLatLngs) {
        return "polygon"
    } else {
        throw "Unknown layer type: " + layer;
    }
}

initHitsLayer(map) {
    this.opts.hitsLayer.language = viewerJS.translator.language;
	let hitsLayer = new viewerJS.GeoMap.featureGroup(map, this.opts.hitsLayer);
	map.layers.push(hitsLayer);
	hitsLayer.init(this.opts.features, false);
	return hitsLayer;
}

initHeatmap(hitsLayer) {
	let heatmapQuery = this.opts.hitsLayer.heatmap.mainQuery;
	let heatmapFacetQuery = this.opts.hitsLayer.heatmap.facetQuery;
	let heatmap = L.solrHeatmap(this.opts.hitsLayer.heatmap.heatmapUrl, this.opts.hitsLayer.heatmap.featureUrl, hitsLayer, {
		field: "WKT_COORDS",
		type: "clusters",
		filterQuery: heatmapQuery,
		facetQuery: heatmapFacetQuery,
		labelField: this.opts.hitsLayer.heatmap.labelField,
		queryAdapter: "goobiViewer"    
	});
	heatmap.addTo(this.geoMap.map);
	return heatmap;
}

</script>

</geoMapSearch>