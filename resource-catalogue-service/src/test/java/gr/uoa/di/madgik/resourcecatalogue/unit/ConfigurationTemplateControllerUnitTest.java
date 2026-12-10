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

import gr.uoa.di.madgik.catalogue.domain.Model;
import gr.uoa.di.madgik.catalogue.domain.Section;
import gr.uoa.di.madgik.catalogue.domain.UiField;
import gr.uoa.di.madgik.catalogue.exception.ValidationException;
import gr.uoa.di.madgik.catalogue.service.ModelService;
import gr.uoa.di.madgik.resourcecatalogue.config.NodeProperties;
import gr.uoa.di.madgik.resourcecatalogue.controllers.registry.ConfigurationTemplateController;
import gr.uoa.di.madgik.resourcecatalogue.service.ConfigurationTemplateInstanceService;
import gr.uoa.di.madgik.resourcecatalogue.service.ConfigurationTemplateService;
import gr.uoa.di.madgik.resourcecatalogue.service.FederationLinkageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class ConfigurationTemplateControllerUnitTest {

    @Mock
    private ConfigurationTemplateService service;
    @Mock
    private ConfigurationTemplateInstanceService instanceService;
    @Mock
    private ModelService modelService;
    @Mock
    private NodeProperties nodeProperties;
    @Mock
    private FederationLinkageService federationLinkageService;

    private ConfigurationTemplateController controller;

    @BeforeEach
    void setUp() {
        controller = new ConfigurationTemplateController(service, instanceService, modelService, nodeProperties,
                federationLinkageService);
    }

    @Test
    void singleCorrectlyNamedSection_isAccepted() {
        Model model = model(section("configurationTemplateInstance"));

        check(model);
    }

    @Test
    void nullSubSections_becomeAnEmptyList() {
        Section section = section("configurationTemplateInstance");
        section.setSubSections(null);

        check(model(section));

        assertThat(section.getSubSections()).isEmpty();
    }

    @Test
    void moreThanOneSection_isRejected() {
        Model model = model(section("configurationTemplateInstance"), section("second"));

        assertThatThrownBy(() -> check(model))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("exactly one section");
    }

    @Test
    void noSections_isRejected() {
        assertThatThrownBy(() -> check(model()))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("exactly one section");
    }

    @Test
    void otherSectionName_isRejected() {
        assertThatThrownBy(() -> check(model(section("general"))))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("configurationTemplateInstance");
    }

    @Test
    void fieldsDirectlyOnTheSection_areRejected() {
        Section section = section("configurationTemplateInstance");
        UiField field = new UiField();
        field.setName("title");
        section.setFields(List.of(field));

        assertThatThrownBy(() -> check(model(section)))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("subsections");
    }

    private void check(Model model) {
        ReflectionTestUtils.invokeMethod(controller, "validateModelFieldNames", model);
    }

    private Model model(Section... sections) {
        Model model = new Model();
        model.setName("Name");
        model.setDescription("<p>Description</p>");
        model.setSections(new ArrayList<>(List.of(sections)));
        return model;
    }

    private Section section(String name) {
        Section section = new Section();
        section.setName(name);
        section.setSubSections(new ArrayList<>());
        return section;
    }
}
