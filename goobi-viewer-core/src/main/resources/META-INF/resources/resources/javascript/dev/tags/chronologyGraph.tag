<chronologyGraph>

	
	<div class="widget-chronology-slider__item chronology-slider" if="{this.yearList.length > 0}">
		<div class="chronology-slider__container" ref="container">
			<canvas class="chronology-slider__chart" ref="chart"></canvas>
			<canvas class="chronology-slider__draw" ref="draw"></canvas>
		</div>
		<div class="chronology-slider__input-wrapper" role="group" aria-labelledby="{opts.groupLabelId}">
			<input onchange="{setStartYear}" data-input='number' data-toggle="tooltip"
				data-placement="top" aria-label="{msg.enterYearStart}" title="{msg.enterYearStart}" class="form-control chronology-slider__input-start" ref="input_start" value="{startYear}"></input>
			<div class="chronology-slider__between-year-symbol">-</div>
			<input onchange="{setEndYear}" data-input='number' data-toggle="tooltip"
				data-placement="top" aria-label="{msg.enterYearEnd}" title="{msg.enterYearEnd}" class="form-control chronology-slider__input-end" ref="input_end" value="{endYear}"></input>
			<button ref="button_search" class="btn btn--full chronology-slider__ok-button" data-trigger="triggerFacettingGraph" onclick="{setRange}">{msg.ok}</button>
		</div>
	</div>
	<div hidden ref="line" class="chronology-slider__graph-line"></div>
	<div hidden ref="area" class="chronology-slider__graph-area"></div>
	<div hidden ref="range" class="chronology-slider__graph-range"></div>
	<script>
	
	
		this.yearList = [1];
		this.msg = {};
		this.on( 'mount', function() {   
			
			
			this.lineColor = window.getComputedStyle(this.refs?.line)?.color;
			this.areaColor = window.getComputedStyle(this.refs?.area)?.color;
			this.rangeBorderColor = window.getComputedStyle(this.refs?.range)?.color;
			this.rangeFillColor = window.getComputedStyle(this.refs?.range)?.backgroundColor;
			this.rangeOpacity = window.getComputedStyle(this.refs?.range)?.opacity;
			
			let completeYearMap = this.generateCompleteYearMap(this.opts.datamap);
			
			let chartElement = this.refs.chart;
			this.yearList = Array.from(completeYearMap.keys()).map(y => parseInt(y));
			this.yearValues = Array.from(completeYearMap.values());
			this.startYear = parseInt(opts.startYear);
			this.endYear = parseInt(opts.endYear);
			this.minYear = this.yearList[0];
			this.maxYear = this.yearList[this.yearList.length - 1];
			this.loader = document.getElementById(opts.loader);	
			this.msg = opts.msg;
			this.rtl = $( this.refs.slider ).closest('[dir="rtl"]').length > 0;
			this.reloadingPage = false;
			
			this.chartConfig = {
					type: "line",
					data: {
						labels: this.yearList,
						datasets: [
							{
								data: this.yearValues,
								borderWidth: 1,
								borderColor: this.lineColor,
								backgroundColor: this.areaColor,
								fill: "origin",
							}
						]
					},
					options: {
						// events: ['mousemove', 'mouseout', 'click', 'touchstart', 'touchmove'],
						elements: {
							point: {
								pointStyle: false,
							}
						},
						plugins: {			 		
							legend: {
						        display: false
						    },
							tooltip: {
								  enabled: this.opts.showTooltip?.toLowerCase() == "true",
							      mode: 'index',
							      intersect: false,
							      displayColors: false,
							      
							      callbacks: {
							    	  title: items => String(Math.round(items[0].parsed.x)),
							    	  label: item => item.raw + " " + this.msg.hits
							      }
							},
						},
						scales: {
							y: {
								beginAtZero: true,
								display: false,
							},
							x: {
								type: "linear",
								min: this.minYear,
								max: this.maxYear,
							    ticks: {
							    	maxTicksLimit: 5,
							    	maxRotation: 0,
							    	callback: value => String(Math.round(value))
							    }
							}
						}
					}
					
			}
			if(this.refs.chart) {				
				this.chart = new Chart(chartElement, this.chartConfig);
				this.initDraw();
			
				if(this.startYear > this.yearList[0] || this.endYear < this.yearList[this.yearList.length-1]) {		
					this.drawInitialRange();
				}
				this.update();
			}
		})
		
		generateCompleteYearMap(datamap) {
			// Object keys are not ordered numerically for negative years, so sort explicitly
			let keys = Array.from(datamap.keys()).sort((a, b) => parseInt(a) - parseInt(b));
			let startYear = parseInt(keys[0]);
			let endYear = parseInt(keys[keys.length-1]);
			let yearMap = new Map();
			for(let year = startYear; year <= endYear; year++) {
				let value = datamap.get(year.toString());
				yearMap.set(year, value !== undefined ? value : 0);
			}
			return yearMap;
		}
		
		drawInitialRange() {
			var points = this.chart.getDatasetMeta(0).data;
			if(points && points.length){		
				// Clamp to the nearest available year if the active range lies outside of the data
				let startYearIndex = this.yearList.findIndex(y => y >= this.startYear);
				if(startYearIndex < 0) startYearIndex = this.yearList.length - 1;
				let endYearIndex = this.yearList.findLastIndex(y => y <= this.endYear);
				if(endYearIndex < 0) endYearIndex = 0;
				let x1 = points[startYearIndex].x;
				let x2 = points[endYearIndex].x;
				this.drawRect(x1, x2, this.refs.draw);
			}
		}
		
		initDraw() {
			let width = this.refs.chart.offsetWidth;
			let height = this.refs.chart.offsetHeight;
			this.refs.draw.style.width = width + "px";
			this.refs.draw.style.height = height + "px";
			this.refs.draw.style.position = "absolute";
			this.refs.draw.style.top = 0;
			// a sideways drag selects a range, a swipe up or down still scrolls the page on touch screens
			this.refs.draw.style.touchAction = "pan-y";
			this.refs.container.style.position = "relative";

			let startPoint = undefined;
 			let initialYear = undefined;
			let drawing = false;
			let pointerId = undefined;
			let rangeBefore = undefined;

			// Pointer events cover mouse, touch and pen alike
			this.refs.draw.addEventListener("pointerdown", e => {
				if(!e.isPrimary || e.button !== 0 || drawing) {
					return;
				}
				if(!this.refs["button_search"].disabled) {
					// no compatibility mouse events afterwards, no text selection while dragging
					e.preventDefault();
					try {
						this.refs.draw.setPointerCapture(e.pointerId);
					} catch(error) {
						// moves still arrive while the pointer stays on the graph
					}
					pointerId = e.pointerId;
					rangeBefore = [this.startYear, this.endYear];
					initialYear = this.calculateYearFromEvent(e);
					this.startYear = initialYear;
					this.endYear = initialYear;
					startPoint = this.getPointFromEvent(e, this.refs.draw);
					drawing = true;
					this.refs.draw.getContext("2d").clearRect(0, 0, this.refs.draw.width, this.refs.draw.height);
					this.update();
				}
			})
			// The browser cancels a touch that turns into a page scroll: restore the range shown before
			this.refs.draw.addEventListener("pointercancel", e => {
				if(drawing && e.pointerId === pointerId) {
					drawing = false;
					[this.startYear, this.endYear] = rangeBefore;
					this.refs.draw.getContext("2d").clearRect(0, 0, this.refs.draw.width, this.refs.draw.height);
					if(this.startYear > this.yearList[0] || this.endYear < this.yearList[this.yearList.length-1]) {
						this.drawInitialRange();
					}
					this.update();
				}
			})
			this.refs.draw.addEventListener("mouseout", e => {
				if(drawing) {
					//just stop drawing but keep the area standing. Don
					drawing = false;
				}
				let event = new MouseEvent("mouseout", {
					bubbles: false,
					target: e.target,
					clientX: e.clientX,
					clientY: e.clientY
				});
				this.refs.chart.dispatchEvent(event);	
			});
			this.refs.draw.addEventListener("pointermove", e => {
				if(drawing) {
					if(e.pointerId !== pointerId) {
						return;
					}
					let year = this.calculateYearFromEvent(e);
					if(!isNaN(year)) {
						if(year < initialYear) {
							this.endYear = initialYear;
							this.startYear = year;
						} else {
							this.endYear = year;
							this.startYear = initialYear;
						}
						this.startYear = Math.min(year, this.startYear);
						this.endYear = Math.max(year, this.endYear);
						let currPoint = this.getPointFromEvent(e, this.refs.draw);
						this.drawRect(startPoint.x, currPoint.x, this.refs.draw);
						this.update();
					}
				} else {
					let event = new MouseEvent("mousemove", {
						bubbles: false,
						target: e.target,
						clientX: e.clientX,
						clientY: e.clientY
					});
					this.refs.chart.dispatchEvent(event);			
				}
			})
			this.refs.draw.addEventListener("pointerup", e => {
				if(drawing && e.pointerId === pointerId) {
					drawing = false;
					if(this.startYear && this.endYear) {
						this.setRange();
					}
					this.update();
				}
			})
		}
		
		drawRect(x1, x2, canvas) {
			let scaleX = canvas.width/canvas.getBoundingClientRect().width;
			
		    let x1Scaled = x1*scaleX;
		    let x2Scaled = x2*scaleX;
			let drawContext = canvas.getContext("2d");
			drawContext.clearRect(0,0, canvas.width, canvas.height);
			drawContext.beginPath();
			drawContext.rect(x1Scaled, 1, x2Scaled-x1Scaled, canvas.height-1);
			drawContext.globalAlpha = 1;
			drawContext.strokeStyle = this.rangeBorderColor;
			drawContext.stroke();
 			drawContext.globalAlpha = this.rangeOpacity;
			drawContext.fillStyle = this.rangeFillColor;
			drawContext.fill();
		}
		
		setStartYear(e) {
			e.preventUpdate = true;
			let year = parseInt(e.target.value);
			this.startYear = Math.min.apply(Math, this.yearList.filter((x) => x >= year));
			this.fixDateOrder();
		}
		
		setEndYear(e) {
			e.preventUpdate = true;
			let year = parseInt(e.target.value);
			this.endYear = Math.max.apply(Math, this.yearList.filter((x) => x <= year));
			this.fixDateOrder();
		}
		
		fixDateOrder() {
			if(this.startYear > this.endYear) {
				let temp = this.startYear;
				this.startYear = this.endYear;
				this.endYear = temp;
			}
		}
		
		setRange() {
			    // show loader
			    $( this.loader ).addClass( 'active' );
			    //disable slider inputs and buttons for all chronology sliders 
			    Array.from(document.getElementsByClassName("chronology-slider__input-start")).forEach(element => element.disabled = true);
			    Array.from(document.getElementsByClassName("chronology-slider__input-end")).forEach(element => element.disabled = true);
			    Array.from(document.getElementsByClassName("chronology-slider__ok-button")).forEach(element => element.disabled = true);
			    // set query to hidden input
			    let value = '[' + this.startYear + ' TO ' + this.endYear + ']' ;
			    $(document.getElementById(opts.valueInput)).val(value);
			    // submit form
			    document.getElementById(this.opts.updateFacet)?.click();
		}
			
		calculateYearFromEvent(e) {
			var activePoints = this.chart.getElementsAtEventForMode(e, 'nearest', { axis: "x" }, true);
		    if(activePoints.length > 0) {
		    	let year = this.yearList[activePoints[0].index];
		    	return year;
		    } else {		    	
			    let x = e.clientX - this.refs.chart.getBoundingClientRect().left;
			    return x <= this.chart.chartArea.left ? this.minYear : this.maxYear;
		    }
		}
		
		getPointFromEvent(e, canvas) {
			let currX = e.clientX - canvas.getBoundingClientRect().left;
		    let currY = e.clientY - canvas.getBoundingClientRect().top;
		    return {x: currX, y: currY};
		}
		
		// TRIGGER OK CHRONOLOGY GRAPH BUTTON ON ENTER IN INPUTS
	  this.on('update', function(){
		$(".chronology-slider__input-start, .chronology-slider__input-end").keyup(function(event) {
		    if (event.keyCode === 13) {
		        $('[data-trigger="triggerFacettingGraph"]').click();
		    }
		});
	  })

	  this.on('mount', function(){
		$(".chronology-slider__input-start, .chronology-slider__input-end").keyup(function(event) {
		    if (event.keyCode === 13) {
		        $('[data-trigger="triggerFacettingGraph"]').click();
		    }
		});
	  })

		

		
	
	</script>

</chronologyGraph>