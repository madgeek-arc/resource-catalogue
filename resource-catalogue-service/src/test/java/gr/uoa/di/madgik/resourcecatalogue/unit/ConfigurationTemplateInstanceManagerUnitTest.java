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

import gr.uoa.di.madgik.catalogue.config.CatalogueLibProperties;
import gr.uoa.di.madgik.catalogue.domain.FieldType;
import gr.uoa.di.madgik.catalogue.domain.Model;
import gr.uoa.di.madgik.catalogue.domain.Section;
import gr.uoa.di.madgik.catalogue.domain.StyledString;
import gr.uoa.di.madgik.catalogue.domain.TypeInfo;
import gr.uoa.di.madgik.catalogue.domain.UiField;
import gr.uoa.di.madgik.catalogue.domain.types.CustomProperties;
import gr.uoa.di.madgik.catalogue.exception.ValidationException;
import gr.uoa.di.madgik.catalogue.service.ModelResponseValidator;
import gr.uoa.di.madgik.catalogue.service.ModelService;
import gr.uoa.di.madgik.registry.exception.ResourceNotFoundException;
import gr.uoa.di.madgik.registry.service.GenericResourceService;
import gr.uoa.di.madgik.resourcecatalogue.domain.ConfigurationTemplateBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.ConfigurationTemplateInstanceBundle;
import gr.uoa.di.madgik.resourcecatalogue.manager.ConfigurationTemplateInstanceManager;
import gr.uoa.di.madgik.resourcecatalogue.onboarding.WorkflowService;
import gr.uoa.di.madgik.resourcecatalogue.service.ConfigurationTemplateService;
import gr.uoa.di.madgik.resourcecatalogue.service.FederationLinkageService;
import gr.uoa.di.madgik.resourcecatalogue.service.IdCreator;
import gr.uoa.di.madgik.resourcecatalogue.service.ConfigurationTemplateInstanceService;
import gr.uoa.di.madgik.resourcecatalogue.service.ResourceInteroperabilityRecordService;
import gr.uoa.di.madgik.resourcecatalogue.service.SecurityService;
import gr.uoa.di.madgik.resourcecatalogue.service.VocabularyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConfigurationTemplateInstanceManagerUnitTest {

    private static final String CT_ID = "con/abc123";
    private static final String SECTION = "configurationTemplateInstance";

    @Mock
    private ConfigurationTemplateInstanceService service;
    @Mock
    private ConfigurationTemplateService configService;
    @Mock
    private ResourceInteroperabilityRecordService rirService;
    @Mock
    private SecurityService securityService;
    @Mock
    private IdCreator idCreator;
    @Mock
    private GenericResourceService genericResourceService;
    @Mock
    private VocabularyService vocabularyService;
    @Mock
    private WorkflowService workflowService;
    @Mock
    private ModelService modelService;
    @Mock
    private FederationLinkageService federationLinkageService;

    private ConfigurationTemplateInstanceManager manager;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
        CatalogueLibProperties properties = new CatalogueLibProperties();
        properties.getModel().getValidation().setEnabled(true);
        ModelResponseValidator validator = new ModelResponseValidator(modelService, properties, objectMapper);
        manager = new ConfigurationTemplateInstanceManager(service, configService, rirService, securityService,
                idCreator, genericResourceService, vocabularyService, workflowService, modelService, validator,
                federationLinkageService);
    }

    @Test
    void validInstance_keepsSystemFieldsAndUserFields() {
        stubTemplate("m-1", model("m-1", field("title", true)));
        ConfigurationTemplateInstanceBundle bundle = instance("title", "hello");

        validate(bundle);

        assertThat(bundle.getConfigurationTemplateInstance())
                .containsEntry("id", "cti/1")
                .containsEntry("resourceId", "res/1")
                .containsEntry("configurationTemplateId", CT_ID)
                .containsEntry("nodePID", "node/1")
                .containsEntry("payload", java.util.Map.of("title", "hello"))
                .doesNotContainKey("title");
    }

    @Test
    void instanceAlreadyUnderPayload_isNotWrappedTwice() {
        stubTemplate("m-1", model("m-1", field("title", true)));
        ConfigurationTemplateInstanceBundle bundle = instance("payload", new LinkedHashMap<>(java.util.Map.of("title", "hi")));

        assertThat(validateAndGet(bundle)).containsEntry("payload", java.util.Map.of("title", "hi"));
    }

    @Test
    void storedInstanceWithNullLeftoverNextToPayload_isNotWrappedTwice() {
        stubTemplate("m-1", model("m-1", field("title", true)));
        ConfigurationTemplateInstanceBundle bundle = instance("payload", new LinkedHashMap<>(java.util.Map.of("title", "hi")));
        bundle.getConfigurationTemplateInstance().put("description", null);

        assertThat(validateAndGet(bundle))
                .containsEntry("payload", java.util.Map.of("title", "hi"))
                .doesNotContainKey("description");
    }

    @Test
    void userFieldNextToPayload_isNotMistakenForAWrappedInstance() {
        // a non-null key besides 'payload' is user data: it is wrapped, not silently dropped
        stubTemplate("m-1", model("m-1", field("title", false)));
        ConfigurationTemplateInstanceBundle bundle = instance("payload", new LinkedHashMap<>(java.util.Map.of("title", "hi")));
        bundle.getConfigurationTemplateInstance().put("title", "other");

        assertThatThrownBy(() -> validate(bundle)).isInstanceOf(ValidationException.class);
    }

    @Test
    void nullItemsOfMultivaluedFields_areRemoved() {
        UiField sets = field("sets", false);
        sets.getTypeInfo().setMultiplicity(true);
        stubTemplate("m-1", model("m-1", sets));
        java.util.List<Object> value = new java.util.ArrayList<>();
        value.add(null);
        value.add("a");

        assertThat(validateAndGet(instance("sets", value)))
                .containsEntry("payload", java.util.Map.of("sets", List.of("a")));
        assertThat(validateAndGet(instance("sets", java.util.Collections.singletonList(null))))
                .containsEntry("payload", java.util.Map.of("sets", List.of()));
    }

    @Test
    void fieldNotInModel_isRejected() {
        stubTemplate("m-1", model("m-1", field("title", false)));

        assertThatThrownBy(() -> validate(instance("unknown", "x")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("Extra field");
    }

    @Test
    void missingMandatoryField_isRejected() {
        stubTemplate("m-1", model("m-1", field("title", true)));

        assertThatThrownBy(() -> validate(instance("title", "")))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void usesTheModelOfTheInstancesTemplate() {
        // two models share the resource type; the one referenced by the template must be used
        stubTemplate("m-2", model("m-2", field("other", false)));

        assertThat(validateAndGet(instance("other", "x"))).containsEntry("payload", java.util.Map.of("other", "x"));
    }

    @Test
    void legacyModelWithPayloadComposite_isNotValidated() {
        stubTemplate("m-old", model("m-old", field("payload", false)));

        assertThat(validateAndGet(instance("anything", "x"))).containsEntry("payload", java.util.Map.of("anything", "x"));
    }

    @Test
    void unknownTemplate_isRejected() {
        when(configService.get(CT_ID)).thenThrow(new ResourceNotFoundException(CT_ID, "configuration_template"));
        when(federationLinkageService.getConfigurationTemplateModel(CT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> validate(instance("title", "x")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining(CT_ID);
    }

    // ---- helpers ----

    private void validate(ConfigurationTemplateInstanceBundle bundle) {
        ReflectionTestUtils.invokeMethod(manager, "validateAgainstTemplateModel", bundle);
    }

    private LinkedHashMap<String, Object> validateAndGet(ConfigurationTemplateInstanceBundle bundle) {
        validate(bundle);
        return bundle.getConfigurationTemplateInstance();
    }

    private void stubTemplate(String modelId, Model model) {
        ConfigurationTemplateBundle ct = new ConfigurationTemplateBundle();
        LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", CT_ID);
        payload.put("modelId", modelId);
        ct.setConfigurationTemplate(payload);
        when(configService.get(CT_ID)).thenReturn(ct);
        when(modelService.get(modelId)).thenReturn(model);
    }

    private ConfigurationTemplateInstanceBundle instance(String key, Object value) {
        LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", "cti/1");
        payload.put("resourceId", "res/1");
        payload.put("configurationTemplateId", CT_ID);
        payload.put("nodePID", "node/1");
        payload.put(key, value);
        ConfigurationTemplateInstanceBundle bundle = new ConfigurationTemplateInstanceBundle();
        bundle.setConfigurationTemplateInstance(payload);
        return bundle;
    }

    private Model model(String id, UiField field) {
        Section group = new Section();
        group.setName("group");
        group.setFields(List.of(field));
        Section section = new Section();
        section.setName(SECTION);
        section.setSubSections(List.of(group));
        Model model = new Model();
        model.setId(id);
        model.setResourceType("configuration_template_instance");
        model.setSections(List.of(section));
        return model;
    }

    private UiField field(String name, boolean mandatory) {
        TypeInfo typeInfo = new TypeInfo();
        typeInfo.setType(FieldType.string);
        typeInfo.setProperties(new CustomProperties());
        UiField field = new UiField();
        field.setName(name);
        field.setLabel(StyledString.of(name));
        field.setTypeInfo(typeInfo);
        field.setSubFields(List.of());
        field.getForm().setMandatory(mandatory);
        return field;
    }
}
