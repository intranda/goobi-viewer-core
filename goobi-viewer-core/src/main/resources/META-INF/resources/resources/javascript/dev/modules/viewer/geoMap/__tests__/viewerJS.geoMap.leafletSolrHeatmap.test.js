/**
 * Unit tests for the goobi viewer query adapters of viewerJS.geoMap.leafletSolrHeatmap.
 *
 * The source extends Leaflet classes at load time, so a minimal L stub with
 * Class/GeoJSON.extend and setOptions is installed before the file is
 * evaluated in the global scope.
 */
const fs = require('fs');
const path = require('path');

function extend(props) {
    const Parent = this;
    const Child = function () {
        if (this.initialize) {
            this.initialize.apply(this, arguments);
        }
    };
    Child.prototype = Object.assign(Object.create(Parent.prototype || {}), props);
    Child.extend = extend;
    return Child;
}

global.L = {
    Class: { extend: extend, prototype: {} },
    GeoJSON: { extend: extend, prototype: {} },
    setOptions: function (obj, options) {
        obj.options = Object.assign({}, obj.options, options);
        return obj.options;
    },
};
(0, eval)(fs.readFileSync(path.resolve(__dirname, '..', 'viewerJS.geoMap.leafletSolrHeatmap.js'), 'utf8'));

const layer = {
    _heatmapUrl: '/viewer/api/v1/index/spatial/heatmap/{solrField}',
    featureUrl: '/viewer/api/v1/index/spatial/search/{solrField}',
    _mapViewToWkt: () => '["-180 -90" TO "180 90"]',
};
const bounds = {};

function adapter(name, options) {
    return new L.SolrHeatmapQueryAdapters[name](Object.assign({ field: 'WKT_COORDS' }, options), layer);
}

describe('solrHeatmapSignatureParams', () => {
    test('adds both signatures URL-encoded when the queries are set', () => {
        const params = L.solrHeatmapSignatureParams({
            filterQuery: 'q',
            querySignature: 'a-b_c',
            facetQuery: 'f',
            facetQuerySignature: 'x+y/z',
        });
        expect(params).toBe('&querySignature=a-b_c&facetQuerySignature=x%2By%2Fz');
    });

    test('adds nothing without signatures', () => {
        expect(L.solrHeatmapSignatureParams({ filterQuery: 'q', facetQuery: 'f' })).toBe('');
    });

    test('omits the signature of a query that is not sent', () => {
        expect(L.solrHeatmapSignatureParams({ querySignature: 'a', facetQuerySignature: 'b' })).toBe('');
    });
});

describe('query adapters', () => {
    const options = { filterQuery: '%7B%21join%7Dx', querySignature: 'sig1', facetQuery: 'DC%3Aa', facetQuerySignature: 'sig2' };

    test('goobiViewer heatmap URL carries query and signatures', () => {
        const url = adapter('goobiViewer', options)._solrQuery(bounds);
        expect(url).toContain('/heatmap/WKT_COORDS?');
        expect(url).toContain('&query=%7B%21join%7Dx');
        expect(url).toContain('&facetQuery=DC%3Aa');
        expect(url).toContain('&querySignature=sig1');
        expect(url).toContain('&facetQuerySignature=sig2');
    });

    test('goobiViewer feature URL carries the signatures', () => {
        const url = adapter('goobiViewer', options)._searchHitsSolrQuery(bounds);
        expect(url).toContain('/search/WKT_COORDS?');
        expect(url).toContain('&querySignature=sig1');
        expect(url).toContain('&facetQuerySignature=sig2');
    });

    test('goobiViewerHeatmap URL carries the query signature', () => {
        const url = adapter('goobiViewerHeatmap', { filterQuery: 'x', querySignature: 'sig1' })._solrQuery(bounds);
        expect(url).toContain('&query=x&querySignature=sig1');
    });

    test('URLs without signatures stay unchanged', () => {
        const url = adapter('goobiViewerHeatmap', { filterQuery: 'x' })._solrQuery(bounds);
        expect(url).not.toContain('Signature');
    });
});
