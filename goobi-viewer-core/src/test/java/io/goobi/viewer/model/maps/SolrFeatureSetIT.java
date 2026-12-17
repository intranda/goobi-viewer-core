package io.goobi.viewer.model.maps;

import static io.goobi.viewer.solr.characterization.IndexTestRecords.OPEN;
import static io.goobi.viewer.solr.characterization.IndexTestRecords.RESTRICTED_WORK_OPEN_CHAPTER;

import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.goobi.viewer.AbstractDatabaseAndSolrEnabledTest;
import io.goobi.viewer.exceptions.IndexUnreachableException;
import io.goobi.viewer.exceptions.PresentationException;
import io.goobi.viewer.solr.characterization.AccessScenario;
import io.goobi.viewer.solr.characterization.AccessScenarios;
import io.goobi.viewer.solr.characterization.IndexTestRecords;

class SolrFeatureSetIT extends AbstractDatabaseAndSolrEnabledTest {

    /**
     * @verifies get features
     * @see SolrFeatureSet#setSolrQuery
     */
    @Test
    void setSolrQuery_shouldGetFeatures() throws PresentationException, IndexUnreachableException {
        SolrFeatureSet featureSet = new SolrFeatureSet();
        featureSet.setSearchScope(SolrSearchScope.RECORDS);
        featureSet.setSolrQuery("PI_TOPSTRUCT:37889120");
        featureSet.setMarkerTitleField("cms__geomaps__popup_content__option__metadata");
        Collection<GeoMapFeature> features = featureSet.createFeatures();
        Assertions.assertFalse(features.isEmpty());
    }

    /**
     * @see SolrFeatureSet#getFeaturesAsString()
     * @verifies compute separate features per access condition
     */
    @Test
    void getFeaturesAsString_shouldComputeSeparateFeaturesPerAccessCondition() throws Exception {
        IndexTestRecords.assertAllPresent(List.of(OPEN, RESTRICTED_WORK_OPEN_CHAPTER));
        try {
            AccessScenarios.clearCaches();
            AccessScenarios.applyConfiguration(AccessScenario.SUPERUSER);
            SolrFeatureSet featureSet = new SolrFeatureSet();
            featureSet.setSearchScope(SolrSearchScope.RECORDS);
            featureSet.setSolrQuery("PI:" + OPEN + " PI:" + RESTRICTED_WORK_OPEN_CHAPTER);
            featureSet.setMarkerTitleField("cms__geomaps__popup_content__option__metadata");

            AccessScenarios.bindFacesContext(AccessScenario.SUPERUSER);
            String superuserFeatures = featureSet.getFeaturesAsString();
            AccessScenarios.bindFacesContext(AccessScenario.ANONYMOUS_EXTERNAL);
            String anonymousFeatures = featureSet.getFeaturesAsString();

            Assertions.assertTrue(superuserFeatures.contains(RESTRICTED_WORK_OPEN_CHAPTER), superuserFeatures);
            Assertions.assertTrue(anonymousFeatures.contains(OPEN), anonymousFeatures);
            Assertions.assertFalse(anonymousFeatures.contains(RESTRICTED_WORK_OPEN_CHAPTER), anonymousFeatures);
        } finally {
            AccessScenarios.reset();
        }
    }
}
