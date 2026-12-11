package io.goobi.viewer.model.maps.features;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.solr.common.SolrDocument;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractTest;
import io.goobi.viewer.model.maps.GeoMapFeature;
import io.goobi.viewer.model.maps.SolrSearchScope;
import io.goobi.viewer.model.metadata.Metadata;
import io.goobi.viewer.model.metadata.MetadataParameter;
import io.goobi.viewer.model.metadata.MetadataParameter.MetadataParameterType;

class FeatureGeneratorTest extends AbstractTest {

    private final String COORDINATE_FIELD = "MD_COORDINATES";

    /**
     * @verifies find feature in document
     */
    @Test
    void getFeatures_shouldFindFeatureInDocument() {
        Metadata metadataConfig =
                new Metadata("Label", "{MD_TITLE} in {MD_LOCATION}", List.of(
                        new MetadataParameter(MetadataParameterType.FIELD, "MD_TITLE"),
                        new MetadataParameter(MetadataParameterType.FIELD, "MD_LOCATION")));

        LabelCreator titleGenerator = new LabelCreator(Map.of("_DEFAULT", List.of(metadataConfig)), "");
        FeatureGenerator generator = new FeatureGenerator(List.of(COORDINATE_FIELD), Collections.emptyList(), titleGenerator, titleGenerator);

        SolrDocument mainDoc = new SolrDocument(
                Map.of("PI", "1234", "MD_TITLE", "Document title", "MD_LOCATION", "Göttingen", "MD_COORDINATES", "51.533172 9.935790"));

        MetadataDocument mdDoc = MetadataDocument.fromSolrDocs(mainDoc, Collections.emptyList(), Collections.emptyList());

        List<GeoMapFeature> features = new ArrayList<>(generator.getFeatures(mdDoc, SolrSearchScope.ALL));
        Assertions.assertEquals(features.size(), 1);
        Assertions.assertEquals("Document title in Göttingen", features.get(0).getTitle().getValue().orElse(""));
        Assertions.assertEquals(features.get(0).getItems().size(), 1);
        Assertions.assertEquals("Document title in Göttingen",
                features.get(0).getItems().stream().findFirst().orElse(null).getLabel().getValue().orElse(""));
    }

    /**
     * @verifies find features in metadata docs
     */
    @Test
    void getFeatures_shouldFindFeaturesInMetadataDocs() {
        SolrDocument mainDoc = new SolrDocument(
                Map.of("PI", "1234", "MD_TITLE", "Document title"));

        SolrDocument locationDoc1 = new SolrDocument(
                Map.of("LABEL", "MD_LOCATION", "MD_VALUE", "Göttingen", "MD_COORDINATES", "51.533172 9.935790"));
        SolrDocument locationDoc2 = new SolrDocument(
                Map.of("LABEL", "MD_LOCATION", "MD_VALUE", "Kassel", "MD_COORDINATES", "51.311296 9.484915"));

        LabelCreator titleGenerator = new LabelCreator(Map.of("_DEFAULT", List.of(Metadata.forField("MD_TITLE"))), "");
        LabelCreator entityTitleGenerator = new LabelCreator(Map.of("_DEFAULT", List.of(Metadata.forField("MD_VALUE"))), "");
        FeatureGenerator generator = new FeatureGenerator(List.of(COORDINATE_FIELD), Collections.emptyList(), titleGenerator, entityTitleGenerator);

        MetadataDocument mdDoc = MetadataDocument.fromSolrDocs(mainDoc, Collections.emptyList(), List.of(locationDoc1, locationDoc2));

        List<GeoMapFeature> features = new ArrayList<>(generator.getFeatures(mdDoc, SolrSearchScope.ALL));
        Assertions.assertEquals(2, features.size());
        Assertions.assertEquals("Document title", features.get(0).getTitle().getValue().orElse(""));
        Assertions.assertEquals("Document title", features.get(1).getTitle().getValue().orElse(""));
        Assertions.assertEquals(1, features.get(0).getItems().size());
        Assertions.assertEquals(1, features.get(1).getItems().size());
    }

}
