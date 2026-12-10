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

import gr.uoa.di.madgik.resourcecatalogue.config.properties.CatalogueProperties;
import gr.uoa.di.madgik.resourcecatalogue.config.properties.ResourceProperties;
import gr.uoa.di.madgik.resourcecatalogue.domain.ResourceTypes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CataloguePropertiesFederationPathUnitTest {

    private CatalogueProperties properties;

    @BeforeEach
    void setUp() {
        ResourceProperties service = new ResourceProperties();
        service.setFederationPath("services");
        ResourceProperties datasource = new ResourceProperties();
        Map<ResourceTypes, ResourceProperties> resources = new HashMap<>();
        resources.put(ResourceTypes.SERVICE, service);
        resources.put(ResourceTypes.DATASOURCE, datasource);
        properties = new CatalogueProperties();
        properties.setResources(resources);
    }

    @Test
    void configuredType_returnsPath() {
        assertThat(properties.getFederationPath("service")).isEqualTo("services");
    }

    @Test
    void typeNameIsCaseInsensitive() {
        assertThat(properties.getFederationPath("SERVICE")).isEqualTo("services");
    }

    @Test
    void typeWithoutPath_returnsNull() {
        assertThat(properties.getFederationPath("datasource")).isNull();
    }

    @Test
    void typeNotConfigured_returnsNull() {
        assertThat(properties.getFederationPath("training_resource")).isNull();
    }

    @Test
    void unknownType_returnsNull() {
        assertThat(properties.getFederationPath("no_such_type")).isNull();
    }

    @Test
    void nullType_returnsNull() {
        assertThat(properties.getFederationPath(null)).isNull();
    }
}
