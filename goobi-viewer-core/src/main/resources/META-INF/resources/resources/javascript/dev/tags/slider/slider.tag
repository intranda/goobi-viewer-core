

<slider>

<div ref="container" class="swiper slider-{this.styleName}__container slider-{this.sliderInstance}">
<!-- 	<div class="slider-wrapper-outer"> -->
		<div class="swiper-wrapper slider-{this.styleName}__wrapper">
			<div each="{slide, index in slides}" class="swiper-slide slider-{this.styleName}__slide" ref="slide_{index}">
			</div>
		</div>
<!-- 	</div> -->

	<div if="{this.showStandardNav}" ref="navigation" class="slider-navigation-wrapper slider-navigation-wrapper-{this.styleName} slider-navigation-wrapper-{this.sliderInstance}">
		<div ref="navigationLeft" class="swiper-button-prev"></div>
		<div ref="navigationRight" class="swiper-button-next"></div>
	</div>

	<div if="{this.showStandardPaginator}" ref="paginator" class="swiper-pagination swiper-pagination-wrapper slider-paginator-wrapper-{this.styleName} slider-pagination-{this.sliderInstance}"></div>

	<button if="{this.hasAutoplay && this.slides && this.slides.length}" ref="autoplayToggle" type="button" class="slider-autoplay-toggle slider-{this.styleName}__autoplay-toggle" aria-label="{this.opts.autoplaypausemessage || 'Pause'}" onclick="{toggleAutoplay}"></button>


</div>

<script> 

	//initially show paginator so it can be referenced when amending style config (see this.amendStyle())
	this.showStandardPaginator = true;
	this.showStandardNav = true;

    this.on( 'mount', function() {
    	this.sliderInstance = this.opts.sliderinstanceid;
    	
		this.style = $.extend(true, {}, this.opts.styles.get(this.opts.style));
    	// console.log(this.style);
     	// console.log("mounting 'slider.tag' ", this.opts, this.style);
		this.amendStyle(this.style);
		this.styleName = this.opts.styles.getStyleNameOrDefault(this.opts.style);
		this.prepareSlideAccess();
    	// console.log("init slider with '" + this.opts.style + "''", this.style);
		this.timeout = this.style.timeout ? this.style.timeout : 100000;
		this.maxSlides = this.style.maxSlides ? this.style.maxSlides : 1000;
		this.linkTarget = this.opts.linktarget ? this.opts.linktarget : "_self";
		

    	let pSource;
    	if(this.opts.sourceelement) {
    		let sourceElement = document.getElementById(this.opts.sourceelement);
    		if(sourceElement) {    			
    			pSource = Promise.resolve(JSON.parse(sourceElement.textContent));
//     			console.log("getting source from ", sourceElement.textContent);
    		} else {
    			logger.error("sourceElement was included but no matching dom element found");
    			return;
    		}
    	} else if(this.opts.slides) {
    		let sourceArray = this.opts.slides.replaceAll("_qm_", "?").split("$")
    		pSource = Promise.resolve(sourceArray);
    	}  else {
    		pSource = fetch(this.opts.source)
        	.then(result => result.json());
    	}
    	rxjs.from(pSource)
    	.pipe(
    		rxjs.operators.flatMap(source => source),					//split array into sub-observables
    		rxjs.operators.flatMap(uri => fetch(uri), undefined, 5),	//call urls in list, maximal 5 at a time
    		rxjs.operators.filter(result => result.status == 200),		//drop all failed requests
    		rxjs.operators.takeUntil(rxjs.timer(this.timeout)),			//stop waiting for responses after timeout expires
    		rxjs.operators.flatMap(result => result.json()),			//get json object from response
    		rxjs.operators.map(element => this.createSlide(element)),	//create slide object from response
    		rxjs.operators.filter(element => element != undefined),		//drop all responses which could not be mapped to a slide
    		rxjs.operators.take(this.maxSlides),						//stop after maxSlides slides have been created
    		rxjs.operators.reduce((res, item) => res.concat(item), []),	//create an array out of the sub-observables
    		rxjs.operators.map(array => array.sort( (s1,s2) => s1.order-s2.order ))
    	)
    	.subscribe(slides => this.setSlides(slides))		//add the slides and call update
    });
    
    this.on( 'updated', function() {
    	
    	// console.log("layout = ", this.getLayout());
    	
    	if(this.slides && this.slides.length > 0) {
    		if(this.slider) {
    			this.slider.destroy();
    			
    		}
			this.initSlideTags(this.slides);
    		this.swiper = new Swiper(this.refs.container, this.style.swiperConfig);
    		window.viewerJS.slider.sliders.push(this.swiper);
    		this.initSlideAccess();

    		 
    		// console.log(this.swiper);
    		// console.log(this.refs.container);
    		
    	}
    	
    	if (this.style.onUpdate) {
    		this.style.onUpdate();
    	}
    	
    });
    
    setSlides(slides) {
//     	console.log("set " + slides.length + " slides");
    	this.slides = slides;
    	this.update();
    }
    
    let imagealtmsgkey = this.opts.imagealtmsgkey;
    
    /**
    * Mount riot tag for all <slide> elements using a riot tag named "slide_[style.layout]"
    */
    initSlideTags(slides) {
    	slides.forEach( (slide, index) => {
    		let tagElement = this.refs["slide_" + index];
//     		console.log("mount slide in ", tagElement);
    		riot.mount(tagElement, "slide_" + this.getLayout(),  {
    			stylename: this.styleName,
   				link: this.getLink(slide),
   				link_target: this.linkTarget,
   				image: this.getImage(slide),
   				label: this.translate(slide.label),
   				description: this.translate(slide.description),
   				alttext: this.translate(slide.altText),
   				altimagemsgkey: this.translate(imagealtmsgkey),
    		});
    	});
    }
    
	getElements(source) {
		if(viewerJS.iiif.isCollection(source)) {
			return source.members.filter(member => viewerJS.iiif.isCollection(member));
		} else {
			console.error("Cannot get slides from ", source);
		}
	}
     
    createSlide(element) {
//     	console.log("got element ", element);
    	if(viewerJS.iiif.isCollection(element) || viewerJS.iiif.isManifest(element)) {
    		let slide = { 
    				label : element.label,
    				description : element.description,
    				image : element.thumbnail,
    				link : viewerJS.iiif.getId(viewerJS.iiif.getViewerPage(element)),
    				order : element.order
    		}
    		return slide;
    	} else {
    		return element;
    	}
    }
    
    translate(text) {
    	let translation =  viewerJS.iiif.getValue(text, this.opts.language, this.opts.defaultlanguage);
    	if(!translation) {
    			translation = viewerJS.getMetadataValue(text, this.opts.language, this.opts.defaultlanguage);
    	}
    	return translation;
    }
    
    getImage(slide) {
    	let image = slide.image;
    	if(image == undefined) {
    		return undefined;
    	} else if(viewerJS.isString(image)) {
    		return image;
    	} else if(image.service && (this.style.imageWidth || this.style.imageHeight)) {
    		let url = viewerJS.iiif.getId(image.service) + "/full/" + this.getIIIFSize(this.style.imageWidth, this.style.imageHeight) + "/0/default.jpg"
    		return url;
    	} else if(image["@id"]) {
    		return image["@id"]
    	} else {
    		return image.id;
    	}
    }
    
    getIIIFSize(width, height) {
    	if(width && height) {
    		return "!" + width + "," + height;
    	} else if(width) {
    		return width + ",";
    	} else if(height) {
    		return "," + height;
    	} else {
    		return "max";
    	}
    }
    
    getLink(slide) {
    	if(this.linkTarget == 'none' || this.style.linkSlides === false) {
    		return "";
    	} else {
    		return slide.link;
    	}
    }

    /**
     * @returns {Boolean} true if the visitor asked the system to reduce motion
     */
    prefersReducedMotion() {
    	return Boolean(window.matchMedia) && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    }

    /**
     * Reads from the style whether the slider runs by itself and asks Swiper to mark the slides in view.
     */
    prepareSlideAccess() {
    	this.hasAutoplay = Boolean(this.style.swiperConfig.autoplay);
    	this.autoplayPaused = this.hasAutoplay && this.prefersReducedMotion();
    	this.style.swiperConfig.watchSlidesProgress = true;
    }

    /**
     * Keeps slides out of view out of the tab order and wires the autoplay control: autoplay starts paused for reduced motion,
     * holds while keyboard focus is inside the slider and can be stopped with the toggle button. Swiper moves its slide classes
     * after slideChange, so the transition events are followed as well.
     */
    initSlideAccess() {
    	this.swiper.on("slideChange transitionStart transitionEnd resize update", () => this.updateSlideAccess());
    	this.updateSlideAccess();
    	if(!this.hasAutoplay) {
    		return;
    	}
    	if(this.autoplayPaused) {
    		this.swiper.autoplay.stop();
    	}
    	this.renderAutoplayState();
    	if(!this.focusListenersBound) {
    		this.focusListenersBound = true;
    		this.refs.container.addEventListener("focusin", () => this.pauseForFocus());
    		this.refs.container.addEventListener("focusout", event => this.resumeAfterFocus(event));
    	}
    }

    /**
     * Marks every slide that is not in view as inert, so neither keyboard focus nor a screen reader lands on a hidden slide.
     */
    updateSlideAccess() {
    	let fade = this.style.swiperConfig.effect === "fade";
    	this.swiper.slides.forEach(slide => {
    		let visible = slide.classList.contains("swiper-slide-active") || (!fade && slide.classList.contains("swiper-slide-visible"));
    		slide.inert = !visible;
    	});
    }

    /**
     * Stops or restarts autoplay on behalf of the visitor.
     * @param {Event} event - click event of the toggle button
     */
    toggleAutoplay(event) {
    	event.preventUpdate = true;
    	if(!this.swiper) {
    		return;
    	}
    	this.autoplayPaused = !this.autoplayPaused;
    	if(this.autoplayPaused) {
    		this.swiper.autoplay.stop();
    	} else {
    		this.swiper.autoplay.start();
    	}
    	this.renderAutoplayState();
    }

    /**
     * Shows on the toggle button whether autoplay is stopped; its name says what a click does next. A slider mounted without the
     * two messages still gets a name.
     */
    renderAutoplayState() {
    	let toggle = this.refs.autoplayToggle;
    	if(toggle) {
    		toggle.classList.toggle("-paused", this.autoplayPaused);
    		toggle.setAttribute("aria-label", this.autoplayPaused ? this.opts.autoplayplaymessage || "Play" : this.opts.autoplaypausemessage || "Pause");
    	}
    }

    /**
     * Holds autoplay while keyboard focus is inside the slider.
     */
    pauseForFocus() {
    	if(!this.autoplayPaused) {
    		this.swiper.autoplay.stop();
    	}
    }

    /**
     * Continues autoplay once focus has left the slider, unless the visitor stopped it.
     * @param {FocusEvent} event - focusout event from inside the slider
     */
    resumeAfterFocus(event) {
    	if(!this.autoplayPaused && !this.refs.container.contains(event.relatedTarget)) {
    		this.swiper.autoplay.start();
    	}
    }
    
    /** Texts Swiper names its controls with and announces. A text the page does not pass leaves the default of Swiper in place. */
    getA11yMessages() {
    	const bullet = this.opts.paginationbulletmessage;
    	const messages = {
    		prevSlideMessage: this.opts.prevslidemessage,
    		nextSlideMessage: this.opts.nextslidemessage,
    		firstSlideMessage: this.opts.firstslidemessage,
    		lastSlideMessage: this.opts.lastslidemessage,
    		paginationBulletMessage: bullet && bullet + ' \{\{index\}\}',
    	};
    	return Object.fromEntries(Object.entries(messages).filter(([, text]) => text));
    }
    
    amendStyle(styleConfig) {
    	let swiperConfig = styleConfig.swiperConfig;
    	if(swiperConfig.pagination && !swiperConfig.pagination.el)  {
    		
    		if (this.opts.paginator != 'none') {
    			swiperConfig.pagination.el = this.opts.paginator;
    			// console.log('paginator: ' + this.opts.paginator);
        		this.showStandardPaginator = false;
    		} else {
        		swiperConfig.pagination.el = '.slider-pagination-' + this.sliderInstance;
        		this.showStandardPaginator = true;
        		// console.log('paginator else:');
    		}

    		// console.log('log swiper pagination el: ' + swiperConfig.pagination.el); 

    	} else {
    		this.showStandardPaginator = false;
    		// console.log('paginator dont show: ');
    	}
    	
	  	swiperConfig.a11y = this.getA11yMessages();
	  	
    	if(swiperConfig.navigation && swiperConfig.navigation.prevEl == '.swiper-button-prev' && swiperConfig.navigation.nextEl == '.swiper-button-next')  {
				// console.log('std navigation activated')
        		this.showStandardNav = true;
    	} else {
    		this.showStandardNav = false;
    		// console.log('std nav hidden');
    	}
	  	 
	}
    
    getLayout() {
    	let layout = this.style.layout ? this.style.layout : 'default';
    	// console.log('layout:' + this.style.layout); 
    	return layout;
    }
    
</script>

</slider>