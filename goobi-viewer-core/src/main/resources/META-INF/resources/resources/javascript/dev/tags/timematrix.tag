<timematrix>

	<div class="timematrix__subarea">
        <!-- LOADER -->
		<span class="timematrix__loader" ref="loader">
			<img if="{loading}" src="{opts.contextPath}resources/images/infinity_loader.svg" class="img-fluid" alt="" />
		</span> 
	</div>

	<div class="timematrix__selection">
		<div id="locateTimematrix">
			<div class="timematrix__bar">
				<div class="timematrix__period">
					<span>{translate("timematrix__timePeriod")}:</span>&#xA0;

					<input tabindex="-1" readonly aria-label="{translate('aria_label__timeline_period_start')}" class="timematrix__selectionRangeInput" ref="inputStartYear" value="{this.startYear}" maxlength="4" />
					&#xA0;<span>-</span>&#xA0; <!-- The spaces created are inserted outside of the span using hexa-code, since the spaces typed in the span caused different spacing in the different themes and the entities in the span had no effect -->
					<input tabindex="-1" readonly aria-label="{translate('aria_label__timeline_period_end')}" class="timematrix__selectionRangeInput" ref="inputEndYear" value="{this.endYear}" maxlength="4" />

				</div>
				<div class="timematrix__hitsForm">
					<div class="timematrix__hitsInput">
						<span>{translate("timematrix__maxResults")}: &#xA0;</span>
							<input onChange="{updateHitsPerPage}" type="text" id="hitsPerPage" class="hitsPerPage" name="hitsPerPage" value="{this.maxHits}" placeholder="" maxlength="5" aria-label="{translate('aria_label__timeline_hits')}"/>
					</div>
				</div>
			</div>
			<div id="slider-range" ref="sliderRange"></div>
			<button type="submit" ref="setTimematrix" class="btn btn--full setTimematrix">{translate("timematrix__calculate")}</button>
		</div>
	</div>

	<div class="timematrix__objects">
	<label if="{!loading && manifests.length == 0}">{translate("hitsZero")}</label>
	<div each="{manifest in manifests}" class="timematrix__content">
			<div class="timematrix__img">
			<a href="{getViewerUrl(manifest)}" onmouseenter="{showFullTitle}"> <img ref="image" src="{getImageUrl(manifest)}"
				class="timematrix__image" data-viewer-thumbnail="thumbnail"  alt="" aria-hidden="true"
				data-viewer-access-denied-url="{getAccessDeniedThumbnailUrl(manifest)}"
				onLoad="$(this).parents('.timematrix__img').css('background', 'transparent')" />
					<div class="timematrix__text">	
						<p if="{hasTitle(manifest)}" name="timetext" class="timetext">{getDisplayTitle(manifest)}</p>
					</div>
				</a>
			</div>	
		</div> 
	</div>
 
	<script>
		this.manifests = [];
		this.loading = true;
	
		this.on( 'updated', function() {
		    if(this.refs.image) {
		        if(Array.isArray(this.refs.image)) {		            
				    this.refs.image.forEach(ele => {
				        if(!ele.src) {			            
				        	viewerJS.thumbnailLoader.load(ele);
				        }
				    })
		        } else {
		            viewerJS.thumbnailLoader.load(this.refs.image)
		        }
		    }
		});
		
	    this.on( 'mount', function() {
	        
	        let restoredValues = this.restoreValues();
	        if(restoredValues) {
	            this.startYear = restoredValues.startYear;
		        this.endYear = restoredValues.endYear;
		        this.maxHits = restoredValues.maxHits;
	        } else {	            
		        this.startYear = this.opts.minYear;
		        this.endYear = this.opts.maxYear;
		        this.maxHits = this.opts.maxHits;
	        }
	        
	        
	        
	        this.updateTimeMatrix = new rxjs.Subject();
	        
	//         $( this.opts.button ).on( "click", this.updateRange );
	        this.updateTimeMatrix.pipe(
	                rxjs.operators.map( e => this.getIIIFApiUrl()),
	                rxjs.operators.switchMap( url => {
	                    //console.log("fetch ", url);
	                    this.loading = true;
	                    this.update();
	                    return fetch(url);
	                }),
	                rxjs.operators.switchMap( result => {
// 	                    console.log("received result ", result);
	                    return result.json();
	                }),
	                ).subscribe(json => { 
	                    this.manifests = json.orderedItems ? json.orderedItems : [];
	                    //console.log("manifests = ", this.manifests, json);
	                    this.loading = false;
	                    this.update();
	                })
	             
	
	        this.initSlider( this.opts.slider, this.startYear, this.endYear, this.opts.minYear, this.opts.maxYear );
	        this.updateTimeMatrix.next();
	    } );
	    
	    getViewerUrl(manifest) {
	        let viewer  = manifest.rendering;
	        if(Array.isArray(viewer)) {
	            viewer = viewer.find(r => r.format == "text/html");
	        }
	        if(viewer) {
	            return viewer["@id"];
	        } else {
	            return "";
	        }
	    }
	    
	    getImageUrl(manifest) {
	        if(manifest.thumbnail) {
	            let url = manifest.thumbnail["@id"];
	            return url;
	        }
	    }
	    
	    /**
	     * Extracts an optional custom access denied thumbnail URL for the current language from JSON.
	     */
	    getAccessDeniedThumbnailUrl(manifest) {
	    	try {
	    		const uris = manifest.accessDeniedThumbnailUris;
	    		if (!uris) { 
	    		    return null;
	    		}
	    		const uri = uris[this.opts.language];
	    		return uri || null;
	    		} catch (e) {
	    		    console.error("getAccessDeniedThumbnailUrl() failed:", e);
	    		    return null;
	    		} 
	    }
	    
	    /**
	     * Gives the link the full title as tooltip while the tile cuts the title off.
	     * @param {MouseEvent} event - mouseenter on the link of a tile
	     */
	    showFullTitle(event) {
	        event.preventUpdate = true;
	        let link = event.currentTarget;
	        let text = link.querySelector(".timetext");
	        if(text && text.scrollHeight > text.clientHeight + 1) {
	            link.setAttribute("title", text.textContent);
	        } else {
	            link.removeAttribute("title");
	        }
	    }
	    
	    /**
	     * Escape hides the title of the tile under the pointer or the focus, so the image behind it can be seen.
	     * The title returns once neither pointer nor focus are on the tile.
	     * @param {KeyboardEvent} event - keydown anywhere on the page
	     */
	    dismissTitles(event) {
	        if(event.key !== "Escape") {
	            return;
	        }
	        let focused = document.activeElement ? document.activeElement.closest(".timematrix__img") : null;
	        let hovered = this.root.querySelector(".timematrix__img:hover");
	        new Set([focused, hovered]).forEach(tile => {
	            if(!tile || !this.root.contains(tile) || tile.classList.contains("-dismissed")) {
	                return;
	            }
	            let restore = leave => {
	                let stillFocused = leave.type === "mouseleave" && tile.contains(document.activeElement);
	                let stillHovered = leave.type === "focusout" && tile.matches(":hover");
	                if(stillFocused || stillHovered) {
	                    return;
	                }
	                tile.classList.remove("-dismissed");
	                tile.removeEventListener("mouseleave", restore);
	                tile.removeEventListener("focusout", restore);
	            };
	            tile.classList.add("-dismissed");
	            tile.addEventListener("mouseleave", restore);
	            tile.addEventListener("focusout", restore);
	        });
	    }
	    
	    bindDismissKey() {
	        document.addEventListener("keydown", this.dismissTitles);
	    }
	    
	    unbindDismissKey() {
	        document.removeEventListener("keydown", this.dismissTitles);
	    }
	    
	    this.on("mount", this.bindDismissKey);
	    this.on("unmount", this.unbindDismissKey);
	    
	    hasTitle(manifest) {
	        return manifest.label != undefined;
	    }
	    
	    getDisplayTitle(manifest) {
	        return viewerJS.iiif.getValue(manifest.label, this.opts.language, "en");
	    }
	    
	    
	    getIIIFApiUrl() {
	        var apiTarget = this.opts.contextPath;
	        apiTarget += "api/v1/records/list";
	        apiTarget += "?start=" + this.startYear;
	        apiTarget += "&end=" + this.endYear;
	        apiTarget += "&rows=" + this.maxHits;
	        apiTarget += "&sort=RANDOM";
	        if ( this.opts.subtheme ) {
	            apiTarget += ( "&subtheme=" + this.opts.subtheme );
	        }
	        return apiTarget;
	    }
	    
	    getApiUrl() {
	        // build api target
	        var apiTarget = this.opts.contextPath;
	        apiTarget += 'rest/records/timematrix/range/';
	        apiTarget += $( this.opts.startInput ).val();
	        apiTarget += "/";
	        apiTarget += $( this.opts.endInput ).val();
	        apiTarget += '/';
	        apiTarget += $( this.maxHits ).val();
	        apiTarget += '/';
	        
	        if ( this.opts.subtheme ) {
	            apiTarget += ( "?subtheme=" + this.opts.subtheme );
	        }
	        
	        return apiTarget;
	    }
	
	    initSlider( sliderSelector, startYear, endYear, minYear, maxYear ) {
	        let $slider = $( this.refs.sliderRange );
	        //console.log("init slider ", this.refs.sliderRange)
	        let rtl = $slider.closest('[dir="rtl"]').length > 0;
	        // range slider settings
	        $slider.slider( {
	            range: true,
	            min: minYear,
	            max: maxYear,
	            values: viewerJS.helper.mirrorRangeForRtl( [ startYear, endYear ], minYear, maxYear, rtl ),
	            slide: function( event, ui ) {
	                let range = viewerJS.helper.mirrorRangeForRtl( ui.values, minYear, maxYear, rtl );
	                $( this.refs.inputStartYear ).val( range[ 0 ] ).change();
	                this.startYear = parseInt( range[ 0 ] );
	                $( this.refs.inputEndYear ).val( range[ 1 ] ).change();
	                this.endYear = parseInt( range[ 1 ] );
	                this.setHandleValues( $slider, range, rtl );
	            }.bind( this ),
	            stop: (event, ui) => {
	                this.updateTimeMatrix.next();
                    this.storeValues();
	            }
	        } );

	        // In a right-to-left layout the first handle in the DOM holds the end of the range
	        const handleLabels = this.toHandleOrder( [ this.translate( 'aria_label__timeline_period_start' ), this.translate( 'aria_label__timeline_period_end' ) ], rtl );
	        $slider.find( '.ui-slider-handle' ).each( ( index, handle ) => {
	            handle.setAttribute( 'role', 'slider' );
	            handle.setAttribute( 'aria-label', handleLabels[ index ] );
	            handle.setAttribute( 'aria-valuemin', minYear );
	            handle.setAttribute( 'aria-valuemax', maxYear );
	        } );
	        this.setHandleValues( $slider, [ startYear, endYear ], rtl );

	        // set active slider handle to top19 so key events use this handle
	        $slider.find( ".ui-slider-handle" ).on( 'mousedown', function() {
	            $( '.ui-slider-handle' ).removeClass( 'top' );
	            $( this ).addClass( 'top' );
	        } );
	    }

	    /**
	     * Mirrors the range values onto the slider handles for assistive technology.
	     * @param {jQuery} $slider the range slider
	     * @param {number[]} values start and end year, in reading order
	     * @param {boolean} rtl whether the slider sits in a right-to-left layout
	     */
	    setHandleValues( $slider, values, rtl ) {
	        const handleValues = this.toHandleOrder( values, rtl );
	        $slider.find( '.ui-slider-handle' ).each( ( index, handle ) => {
	            handle.setAttribute( 'aria-valuenow', handleValues[ index ] );
	        } );
	    }

	    /**
	     * Puts a [start, end] pair into the DOM order of the slider handles. jQuery UI lays out
	     * handles left to right, so in a right-to-left layout the first handle is the end.
	     * @param {Array} pair values for start and end, in reading order
	     * @param {boolean} rtl whether the slider sits in a right-to-left layout
	     * @returns {Array} the pair in handle order
	     */
	    toHandleOrder( pair, rtl ) {
	        return rtl ? [ pair[ 1 ], pair[ 0 ] ] : pair.slice();
	    }

	    translate(key) {
	        return this.opts.msg[key];
	    }
	    updateHitsPerPage(event) {
	        this.maxHits = event.target.value;
	        this.storeValues();
	        this.updateTimeMatrix.next();
	    }
	    
	    restoreValues() {
	        let string = sessionStorage.getItem("viewer_timematrix");
	        if(string) {
	            let json = JSON.parse(string);
	            return json;
	        } else {
	            return undefined;
	        }
	    }
	    
	    storeValues() {
	        let json = {startYear: this.startYear, endYear: this.endYear, maxHits: this.maxHits}
	        let string = JSON.stringify(json);
	        sessionStorage.setItem("viewer_timematrix", string);
	    }

	    
	</script> 

</timematrix>
