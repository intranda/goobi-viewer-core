<slide_default>
	<a class="swiper-link slider-{this.opts.stylename}__link" href="{this.opts.link || undefined}" target="{this.opts.link_target}" rel="noopener">
		<div class="swiper-heading slider-{this.opts.stylename}__header">{this.opts.label}</div>
		<img class="swiper-image slider-{this.opts.stylename}__image" ref="image" src="{this.opts.image}" alt=""/>
		<p class="swiper-description slider-{this.opts.stylename}__description" ref="description"></p> 
	</a>

	<!-- THIS IS NEEDED BECAUSE OF HTML ESCAPING FOR THE COLLECTION DESCRIPTIONS -->
	<script>
		this.on("mount", () => {
			if(this.refs.description) {
				   this.refs.description.innerHTML = this.opts.description;
			}
			this.setAltText();
		});

		/** Riot drops attributes without value: an image without alternative text keeps an empty alt, the link text names the slide. */
		setAltText() {
			this.refs.image.setAttribute('alt', this.opts.alttext || '');
		}
	</script>
</slide_default>