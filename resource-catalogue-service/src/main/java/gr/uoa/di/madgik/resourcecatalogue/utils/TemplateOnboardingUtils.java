/*
 * Copyright 2017-2026 OpenAIRE AMKE & Athena Research and Innovation Center
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package gr.uoa.di.madgik.resourcecatalogue.utils;

import gr.uoa.di.madgik.registry.domain.FacetFilter;
import gr.uoa.di.madgik.resourcecatalogue.domain.Bundle;
import gr.uoa.di.madgik.resourcecatalogue.service.ResourceCatalogueGenericService;
import gr.uoa.di.madgik.resourcecatalogue.service.VocabularyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;

import java.util.ArrayList;
import java.util.List;

public final class TemplateOnboardingUtils {

    private static final Logger logger = LoggerFactory.getLogger(TemplateOnboardingUtils.class);

    private TemplateOnboardingUtils() {
    }

    public static <T extends Bundle> Bundle getTemplate(String providerId, Authentication auth,
                                                        ResourceCatalogueGenericService<T> service,
                                                        VocabularyService vocabularyService) {
        List<Bundle> pending = pendingOf(service.getAll(pendingFilter(providerId), auth).getResults(),
                vocabularyService);
        return pending.isEmpty() ? null : pending.getFirst();
    }

    /**
     * The unpublished resources of {@code providerId} that {@code service} holds with status {@code pending}, oldest
     * first, read without any access restriction.
     */
    public static <T extends Bundle> List<Bundle> getPendingResources(String providerId,
                                                                      ResourceCatalogueGenericService<T> service,
                                                                      VocabularyService vocabularyService) {
        return pendingOf(service.getAll(pendingFilter(providerId)).getResults(), vocabularyService);
    }

    private static FacetFilter pendingFilter(String providerId) {
        FacetFilter ff = new FacetFilter();
        ff.addFilter("resource_owner", providerId);
        ff.addFilter("published", false);
        ff.addFilter("status", "pending");
        ff.setQuantity(Integer.MAX_VALUE);
        ff.addOrderBy("registeredAt", "asc");
        return ff;
    }

    private static <T extends Bundle> List<Bundle> pendingOf(List<T> results, VocabularyService vocabularyService) {
        if (results == null) {
            return List.of();
        }
        String pending = vocabularyService.get("pending").getId();
        List<Bundle> pendingResources = new ArrayList<>();
        for (T bundle : results) {
            if (bundle.getStatus() == null || bundle.getStatus().isBlank()) {
                logger.debug("Resource {} has no status", bundle.getId());
            } else if (bundle.getStatus().equals(pending)) {
                pendingResources.add(bundle);
            }
        }
        return pendingResources;
    }
}
