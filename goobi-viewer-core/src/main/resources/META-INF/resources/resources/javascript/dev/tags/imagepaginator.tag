<imagepaginator>

    <virtual if="{opts.enablePageNavigation}">
        <!-- FIRST PAGE -->
        <li if="{opts.numPages > 2}" class="image-controls__action {opts.rtl ? 'end' : 'start'} {isFirstPage() ? 'inactive' : ''}">
           
           	<!-- NOT SEQUENCE MODE -->
            <a if="{!isFirstPage() && !isSequenceMode(opts.firstPageNumber)}" data-target="paginatorFirstPage" href="{getPageUrl(opts.firstPageNumber)}" title="{msg.firstImage}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="firstImageLabel">
                <virtual if="{!opts.rtl}">
                	<yield from="first-page"/>
                </virtual>
                <virtual if="{opts.rtl}">
                	<yield from="last-page"/>
                </virtual>
                <span id="firstImageLabel" class="labeltext">{msg.firstImage}</span>
            </a> 
            <!-- SEQUENCE MODE -->
            <button if="{!isFirstPage() && isSequenceMode(opts.firstPageNumber)}" data-target="paginatorFirstPage" onclick="{gotoFirstPage}" type="button" title="{msg.firstImage}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="firstImageLabel">
                <virtual if="{!opts.rtl}">
                	<yield from="first-page"/>
                </virtual>
                <virtual if="{opts.rtl}">
                	<yield from="last-page"/>
                </virtual>
                <span id="firstImageLabel" class="labeltext">{msg.firstImage}</span>
            </button>
            <!-- DISABLED -->
            <span if="{isFirstPage()}" role="button" aria-disabled="true" aria-label="{msg.firstImage}">
                <virtual if="{!opts.rtl}">
                	<yield from="first-page"/>
                </virtual>
                <virtual if="{opts.rtl}">
                	<yield from="last-page"/>
                </virtual>
            </span>
        </li>

		<!-- PREV PAGE -->
        <virtual each="{step in opts.navigationSteps.slice().reverse()}" if="{opts.numPages > step}">
        	<li class="image-controls__action page-browse prev {getPageNumberMinus(step) < opts.firstPageNumber ? 'inactive' : ''}">
            	<!-- NOT SEQUENCE MODE -->
                <a if="{getPageNumberMinus(step) >= opts.firstPageNumber && !isSequenceMode(getPageNumberMinus(step))}" data-target="paginatorPrevPage" href="{getPageUrl(getPageNumberMinus(step))}" title="{getStepLabel(step, false)}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="imageLabel-back-{step}">
	                <virtual if="{!opts.rtl && step == 1}">
	                	<yield from="prev-page"/>
	                </virtual>
	                <virtual if="{opts.rtl && step == 1}">
	                	<yield from="next-page"/>
	                </virtual>
                    <virtual if="{!opts.rtl && step > 1}">-{step}</virtual>
                    <virtual if="{opts.rtl && step > 1}">+{step}</virtual>
                    <span id="imageLabel-back-{step}" class="labeltext">{getStepLabel(step, false)}</span>
                </a>
                <!-- SEQUENCE MODE -->
                <button if="{getPageNumberMinus(step) >= opts.firstPageNumber && isSequenceMode(getPageNumberMinus(step))}" data-target="paginatorPrevPage" onclick="{navigateBack}"  type="button" title="{getStepLabel(step, false)}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="imageLabel-back-{step}">
	                <virtual if="{!opts.rtl && step == 1}">
	                	<yield from="prev-page"/>
	                </virtual>
	                <virtual if="{opts.rtl && step == 1}">
	                	<yield from="next-page"/>
	                </virtual>
                    <virtual if="{!opts.rtl && step > 1}">-{step}</virtual>
                    <virtual if="{opts.rtl && step > 1}">+{step}</virtual>
                    <span id="imageLabel-back-{step}" class="labeltext">{getStepLabel(step, false)}</span>
                </button>
                <!-- DISABLED -->
                <span if="{getPageNumberMinus(step) < opts.firstPageNumber}" role="button" aria-disabled="true" aria-label="{getStepLabel(step, false)}">
	                <virtual if="{!opts.rtl && step == 1}">
	                	<yield from="prev-page"/>
	                </virtual>
	                <virtual if="{opts.rtl && step == 1}">
	                	<yield from="next-page"/>
	                </virtual>
                     <virtual if="{!opts.rtl && step > 1}">-{step}</virtual>
                     <virtual if="{opts.rtl && step > 1}">+{step}</virtual>
                </span>
        	</li>
		</virtual>
		
        <li if="{opts.showDropdown}" class="image-controls__action select">
            <div class="custom-control custom-control--select">
                <select ref="dropdown" id="pageDropdown" data-change-on-confirm aria-label="{msg.aria_label__select_page}" onchange="{changeDropdownValue}">
                    <option each="{item in opts.pageList}" value="{item.value}" title="{item.description ? item.description : item.label}">{item.label}</option>
                </select>
            </div>
        </li>

		<!-- NEXT PAGE -->
		<virtual each="{step in opts.navigationSteps}" if="{opts.numPages > step}">
        	<li class="image-controls__action page-browse next {getPageNumberPlus(step) > opts.lastPageNumber ? 'inactive' : ''}">
                <!-- NOT SEQUENCE MODE -->
                <a if="{getPageNumberPlus(step) <= opts.lastPageNumber && !isSequenceMode(getPageNumberPlus(step))}" data-target="paginatorNextPage" href="{getPageUrl(getPageNumberPlus(step))}" title="{getStepLabel(step, true)}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="imageLabel-forward-{step}">
	                <virtual if="{!opts.rtl && step == 1}">
	                	<yield from="next-page"/>
	                </virtual> 
	                <virtual if="{opts.rtl && step == 1}">
	                	<yield from="prev-page"/>
	                </virtual>
                    <virtual if="{!opts.rtl && step > 1}">+{step}</virtual>
                    <virtual if="{opts.rtl && step > 1}">-{step}</virtual>
                    <span id="imageLabel-forward-{step}" class="labeltext">{getStepLabel(step, true)}</span>
                </a>
                <!-- SEQUENCE MODE -->
                <button if="{getPageNumberPlus(step) <= opts.lastPageNumber && isSequenceMode(getPageNumberPlus(step))}" data-target="paginatorNextPage" onclick="{navigateForward}" type="button" title="{getStepLabel(step, true)}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="imageLabel-forward-{step}">
	                <virtual if="{!opts.rtl && step == 1}">
	                	<yield from="next-page"/>
	                </virtual>
	                <virtual if="{opts.rtl && step == 1}">
	                	<yield from="prev-page"/>
	                </virtual>
                    <virtual if="{!opts.rtl && step > 1}">+{step}</virtual>
                    <virtual if="{opts.rtl && step > 1}">-{step}</virtual>
                    <span id="imageLabel-forward-{step}" class="labeltext">{getStepLabel(step, true)}</span>
                </button>
                <!-- DISABLED -->
                <span if="{getPageNumberPlus(step) > opts.lastPageNumber}" role="button" aria-disabled="true" aria-label="{getStepLabel(step, true)}">
	                <virtual if="{!opts.rtl && step == 1}">
	                	<yield from="next-page"/>
	                </virtual>
	                <virtual if="{opts.rtl && step == 1}">
	                	<yield from="prev-page"/>
	                </virtual>
                    <virtual if="{!opts.rtl && step > 1}">+{step}</virtual>
                    <virtual if="{opts.rtl && step > 1}">-{step}</virtual>
                </span>
        	</li>
		</virtual>

        <!-- LAST PAGE -->
        <li if="{opts.numPages > 2}" class="image-controls__action {opts.rtl ? 'start' : 'end'} {isLastPage() ? 'inactive' : ''}">
            <!-- NOT SEQUENCE MODE -->
            <a if="{!isLastPage() && !isSequenceMode(opts.lastPageNumber)}" data-target="paginatorLastPage" href="{getPageUrl(opts.lastPageNumber)}" title="{msg.lastImage}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="lastImageLabel">
                <virtual if="{!opts.rtl}">
                	<yield from="last-page"/>
                </virtual>
                <virtual if="{opts.rtl}">
                	<yield from="first-page"/>
                </virtual>
                <span id="lastImageLabel" class="labeltext">{msg.lastImage}</span>
            </a>
            <!-- SEQUENCE MODE -->
            <button if="{!isLastPage() && isSequenceMode(opts.lastPageNumber)}" data-target="paginatorLastPage" onclick="{gotoLastPage}" type="button" title="{msg.lastImage}" data-toggle="tooltip" data-placement="{opts.tooltipPlacement}" aria-labelledby="lastImageLabel">
                <virtual if="{!opts.rtl}">
                	<yield from="last-page"/>
                </virtual>
                <virtual if="{opts.rtl}">
                	<yield from="first-page"/>
                </virtual>
                <span id="lastImageLabel" class="labeltext">{msg.lastImage}</span>
            </button>
            <!-- DISABLED -->
            <span if="{isLastPage()}" role="button" aria-disabled="true" aria-label="{msg.lastImage}">
                <virtual if="{!opts.rtl}">
                	<yield from="last-page"/>
                </virtual>
                <virtual if="{opts.rtl}">
                	<yield from="first-page"/>
                </virtual>
            </span>
        </li>

    </virtual>

    <script>

        this.currentPageNumbers = [0];
        this.msg = {};

        this.on("mount", () => {
        	// console.log("this", this);
            this.currentPageNumbers = this.parsePageNumbers(this.opts.currentPageNumber);
            this.msg = this.opts.msg;
            if(this.opts.update) {
                this.opts.update.subscribe(pageNumberString => {
                	const pageNumber = parseInt(pageNumberString);
                    this.currentPageNumbers = this.isDoublePageMode() ? [pageNumber, pageNumber+1] : [pageNumber];
                    this.update();
                });
            }
            this.update();
        });

        this.on("update", () => {
        	// console.log("UPDATE");
            //hide all tooltips. Otherwise if elements are replaced after the update, old tooltips may be shown indefinitely
            $("[data-toggle='tooltip']").tooltip('hide');
            if(this.refs.dropdown) {
                this.refs.dropdown.value = this.isDoublePageMode() ? (this.currentPageNumbers[0] + "-" + this.currentPageNumbers[0]) : this.currentPageNumbers[0];
                // console.log("set ", this.refs.dropdown.value, " to ", this.currentPageNumbers[0] + "-" + this.currentPageNumbers[0], this.isDoublePageMode());
            }
        });

        parsePageNumbers(pageNoString) {
        	return pageNoString.match(/\d+/g).map(s => Number(s));
        }
        
        getPageNumberMinus(step) {
        	if(this.isDoublePageMode()) {
        		return this.currentPageNumbers[0] - 2 * step;
        	} else {
        		return this.currentPageNumbers[0] - step;
        	}
        }
        
        /**
         * Returns the label of a page step control: the single-page message for step 1, otherwise the count and direction.
         *
         * @param {number} step number of pages the control moves
         * @param {boolean} forward true for the forward direction
         * @returns {string} the label
         */
        getStepLabel(step, forward) {
            if (step === 1) {
                return forward ? this.msg.nextImage : this.msg.prevImage;
            }
            return `${step} ${forward ? this.msg.stepForward : this.msg.stepBack}`;
        }

        getPageNumberPlus(step) {
        	if(this.isDoublePageMode()) {
        		return this.currentPageNumbers[0] + 2 * step;
        	} else {
        		return this.currentPageNumbers[0] + step;
        	}
        }
        
        getPageUrl(pageNo) {
         	if(this.isDoublePageMode()) {
         		return this.opts.pageUrlTemplate(pageNo + "-" + (pageNo+1));
         	} else {        		
            	return this.opts.pageUrlTemplate(pageNo);
         	}
        }

        gotoFirstPage() {
            this.gotoPage(this.opts.firstPageNumber);
        }

        gotoLastPage() {
            this.gotoPage(this.opts.lastPageNumber);
        }

        navigateBack(e) {
            const step = e.item.step;
            if(this.isDoublePageMode()) {
            	this.gotoPage(this.currentPageNumbers[0] - 2 * step);
            } else {            	
            	this.gotoPage(this.currentPageNumbers[0] - step);
            }
        }

        navigateForward(e) {
            const step = e.item.step;
            if(this.isDoublePageMode()) {
            	this.gotoPage(this.currentPageNumbers[0] + 2 * step);
            } else {            	
            	this.gotoPage(this.currentPageNumbers[0] + step);
            }
        }

        gotoPage(pageNumber) {
        	if(this.isDoublePageMode()) {
        		this.currentPageNumbers = [pageNumber, pageNumber+1];
        	} else {
				this.currentPageNumbers = [pageNumber];
        	}
            if(this.opts.onUpdate) {
                this.opts.onUpdate(pageNumber);
            }
        }

        changeDropdownValue(e) {
            let pageNo = e.target.value;
            if(this.isSequenceMode()) {
                this.gotoPage(pageNo);
            } else {
            	const pageUrl = this.opts.pageUrlTemplate(pageNo); //do not use getPageUrl(pageNo) since that requires a single number value
            	//console.log("nagivate to", pageUrl, pageNo);
                window.location.assign(pageUrl);
            }
        }

        isSequenceMode(pageNo) {
        	
        	if(!this.isImage(pageNo)) {
        		return false;
        	} else {        		
            	return this.opts.navigationMode.toLowerCase() == 'sequence';
        	}
        	
        }
        
        isImage(pageNo) {
        	return this.opts.mimeTypes[pageNo] === undefined || this.opts.mimeTypes[pageNo].startsWith("image");
        }

        isDoublePageMode() {
            return this.opts.navigationMode.toLowerCase() == 'double'
        }

        isSinglePageMode() {
            return this.opts.navigationMode.toLowerCase() == 'single'
        }

        isFirstPage() {
            return this.currentPageNumbers[0] == this.opts.firstPageNumber;
        }

        isLastPage() {
            return this.currentPageNumbers[0] == this.opts.lastPageNumber;
        }

    </script>

</imagepaginator>