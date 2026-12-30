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

package gr.uoa.di.madgik.resourcecatalogue.unit;

import gr.uoa.di.madgik.registry.exception.ResourceNotFoundException;
import gr.uoa.di.madgik.resourcecatalogue.controllers.registry.VocabularyController;
import gr.uoa.di.madgik.resourcecatalogue.domain.Vocabulary;
import gr.uoa.di.madgik.resourcecatalogue.service.VocabularyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VocabularyControllerUnitTest {

    private static final String TYPE = "Scientific subdomain";
    private static final String SUBDOMAIN_ID = "scientific_subdomain-natural_sciences-mathematics";
    private static final String DOMAIN_ID = "scientific_domain-natural_sciences";
    private static final String OTHER_DOMAIN_ID = "scientific_domain-humanities";

    @Mock
    private VocabularyService vocabularyService;

    @InjectMocks
    private VocabularyController controller;

    private Vocabulary subdomain;

    @BeforeEach
    void setUp() {
        subdomain = new Vocabulary();
        subdomain.setId(SUBDOMAIN_ID);
        subdomain.setParentId(DOMAIN_ID);
        when(vocabularyService.get(SUBDOMAIN_ID)).thenReturn(subdomain);
    }

    @Test
    void getByTypeAndId_withoutParent_returnsVocabulary() {
        ResponseEntity<Vocabulary> response = controller.getByTypeAndId(TYPE, SUBDOMAIN_ID, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(subdomain);
    }

    @Test
    void getByTypeAndId_withMatchingParent_returnsVocabulary() {
        ResponseEntity<Vocabulary> response = controller.getByTypeAndId(TYPE, SUBDOMAIN_ID, DOMAIN_ID);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(subdomain);
    }

    @Test
    void getByTypeAndId_withDifferentParent_throwsNotFound() {
        assertThatThrownBy(() -> controller.getByTypeAndId(TYPE, SUBDOMAIN_ID, OTHER_DOMAIN_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getByTypeAndId_withParentOnVocabularyWithoutParent_throwsNotFound() {
        subdomain.setParentId(null);

        assertThatThrownBy(() -> controller.getByTypeAndId(TYPE, SUBDOMAIN_ID, DOMAIN_ID))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
