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

package gr.uoa.di.madgik.resourcecatalogue.manager;

import tools.jackson.databind.ObjectMapper;
import gr.uoa.di.madgik.catalogue.domain.Model;
import gr.uoa.di.madgik.catalogue.domain.Section;
import gr.uoa.di.madgik.catalogue.domain.UiField;
import gr.uoa.di.madgik.catalogue.service.ModelResponseValidator;
import gr.uoa.di.madgik.catalogue.service.ModelService;
import gr.uoa.di.madgik.registry.exception.ResourceException;
import gr.uoa.di.madgik.registry.exception.ResourceNotFoundException;
import gr.uoa.di.madgik.catalogue.exception.ValidationException;
import gr.uoa.di.madgik.registry.service.GenericResourceService;
import gr.uoa.di.madgik.registry.domain.Paging;
import gr.uoa.di.madgik.registry.domain.FacetFilter;
import gr.uoa.di.madgik.resourcecatalogue.domain.ConfigurationTemplateBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.ConfigurationTemplateInstanceBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.ResourceInteroperabilityRecordBundle;
import gr.uoa.di.madgik.resourcecatalogue.dto.UserInfo;
import gr.uoa.di.madgik.resourcecatalogue.onboarding.WorkflowService;
import gr.uoa.di.madgik.resourcecatalogue.service.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.core.Authentication;

import java.lang.reflect.InvocationTargetException;
import java.util.*;

@org.springframework.stereotype.Service("configurationTemplateInstanceManager")
public class ConfigurationTemplateInstanceManager extends ResourceCatalogueGenericManager<ConfigurationTemplateInstanceBundle>
        implements ConfigurationTemplateInstanceService {

    private static final Logger logger = LoggerFactory.getLogger(ConfigurationTemplateInstanceManager.class);
    private final ResourceInteroperabilityRecordService rirService;

    private final ConfigurationTemplateService configService;
    private final SecurityService securityService;
    private final GenericResourceService genericResourceService;
    private final VocabularyService vocabularyService;
    private final ModelService modelService;
    private final ModelResponseValidator modelResponseValidator;
    private final FederationLinkageService federationLinkageService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String PAYLOAD = "payload";

    // keys of an instance that are managed by the catalogue and are not part of the template's form model
    private static final Set<String> SYSTEM_FIELDS =
            Set.of("id", "resourceId", "configurationTemplateId", "nodePID", "catalogueId");

    public ConfigurationTemplateInstanceManager(@Lazy ConfigurationTemplateInstanceService service,
                                                @Lazy ConfigurationTemplateService configService,
                                                @Lazy ResourceInteroperabilityRecordService rirService,
                                                SecurityService securityService, IdCreator idCreator,
                                                GenericResourceService genericResourceService,
                                                VocabularyService vocabularyService,
                                                WorkflowService workflowService,
                                                ModelService modelService,
                                                ModelResponseValidator modelResponseValidator,
                                                @Lazy FederationLinkageService federationLinkageService) {
        super(genericResourceService, idCreator, securityService, vocabularyService, workflowService);
        this.configService = configService;
        this.rirService = rirService;
        this.securityService = securityService;
        this.genericResourceService = genericResourceService;
        this.vocabularyService = vocabularyService;
        this.modelService = modelService;
        this.modelResponseValidator = modelResponseValidator;
        this.federationLinkageService = federationLinkageService;
    }

    public String getResourceTypeName() {
        return "configuration_template_instance";
    }

    @Override
    public ConfigurationTemplateInstanceBundle add(ConfigurationTemplateInstanceBundle cti, Authentication auth) {
//        checkResourceIdAndConfigurationTemplateIdConsistency(cti, auth);
        requireSystemFields(cti);

        cti.markOnboard(vocabularyService.get("approved").getId(), true, UserInfo.of(auth), null);
        cti.setActive(true);
        cti.setCatalogueId(null);
        this.createIdentifiers(cti, getResourceTypeName(), false);
        cti.setId(cti.getIdentifiers().getOriginalId());
        setNodePid(cti);
        validateAgainstTemplateModel(cti);
        // validated above against the model of the instance's template; the generic validation cannot pick it
        ConfigurationTemplateInstanceBundle ret = genericResourceService.add(getResourceTypeName(), cti, false);
        return ret;
    }

    @Override
    public ConfigurationTemplateInstanceBundle update(ConfigurationTemplateInstanceBundle bundle, String comment, Authentication auth) {
        ConfigurationTemplateInstanceBundle existing = get(bundle.getId(), bundle.getCatalogueId());
        restoreSystemFields(bundle, existing);
        // check if there are actual changes in the Service
        if (bundle.equals(existing)) {
            return bundle;
        }
        bundle.markUpdate(UserInfo.of(auth), comment);

        // block user from updating resourceId
        if (!bundle.getConfigurationTemplateInstance().get("resourceId").equals(existing.getConfigurationTemplateInstance().get("resourceId")) &&
                !securityService.hasRole(auth, "ROLE_ADMIN")) {
            throw new ValidationException("You cannot change the Resource Id with which this " +
                    "ConfigurationTemplateInstance is related");
        }
        // block user from updating configurationTemplateId
        if (!bundle.getConfigurationTemplateInstance().get("configurationTemplateId")
                .equals(existing.getConfigurationTemplateInstance().get("configurationTemplateId")) &&
                !securityService.hasRole(auth, "ROLE_ADMIN")) {
            throw new ValidationException("You cannot change the Configuration Template Id with which this " +
                    "ConfigurationTemplateInstance is related");
        }

        setNodePid(bundle);
        validateAgainstTemplateModel(bundle);
        // validated above against the model of the instance's template; the generic validation cannot pick it
        return genericResourceService.update(getResourceTypeName(), bundle, false);
    }

    @Override
    public void delete(ConfigurationTemplateInstanceBundle bundle) {
        blockResourceDeletion(bundle.getStatus(), bundle.getMetadata().isPublished());
        logger.info("Deleting Configuration Template Instance: {}", bundle.getId());
        genericResourceService.delete(getResourceTypeName(), bundle.getId());
    }

    public List<LinkedHashMap<String, Object>> getByConfigurationTemplateId(String id) {
        FacetFilter ff = new FacetFilter();
        ff.setQuantity(10000);
        ff.addFilter("published", false);
        ff.addFilter("configuration_template_id", id);
        List<ConfigurationTemplateInstanceBundle> list = getAll(ff, null).getResults();
        List<LinkedHashMap<String, Object>> ret = new ArrayList<>();
        for (ConfigurationTemplateInstanceBundle bundle : list) {
            ret.add(bundle.getConfigurationTemplateInstance());
        }
        return ret;
    }

    public LinkedHashMap<String, Object> getByResourceAndConfigurationTemplateId(String resourceId, String ctId) {
        FacetFilter ff = new FacetFilter();
        ff.setQuantity(10000);
        ff.addFilter("published", false);
        ff.addFilter("resource_id", resourceId);
        ff.addFilter("configuration_template_id", ctId);

        List<?> list = getAll(ff, null).getResults();
        if (!list.isEmpty()) {
            ObjectMapper mapper = new ObjectMapper();
            ConfigurationTemplateInstanceBundle bundle =
                    mapper.convertValue(list.get(0), ConfigurationTemplateInstanceBundle.class);
            return bundle.getConfigurationTemplateInstance();
        }
        return null;
    }

    private void checkResourceIdAndConfigurationTemplateIdConsistency(ConfigurationTemplateInstanceBundle bundle,
                                                                      Authentication auth) {
        String resourceId = (String) bundle.getConfigurationTemplateInstance().get("resourceId");
        String configurationTemplateId = (String) bundle.getConfigurationTemplateInstance().get("configurationTemplateId");
        // check if the configuration template ID is related to the resource ID
        boolean found = false;
        List<ResourceInteroperabilityRecordBundle> list = rirService.getAll(createFacetFilter(), auth).getResults();
        for (ResourceInteroperabilityRecordBundle rirBundle : list) {
            if (rirBundle.getResourceInteroperabilityRecord().get("resourceId").equals(resourceId)) {
                ConfigurationTemplateBundle ctBundle = configService.get(configurationTemplateId);
                Collection<String> rirIds = (Collection<String>) rirBundle.getResourceInteroperabilityRecord()
                        .get("interoperabilityRecordIds");
                String ctInteroperabilityId = (String) ctBundle.getConfigurationTemplate()
                        .get("interoperabilityRecordId");
                if (rirIds.contains(ctInteroperabilityId)) {
                    found = true;
                    break;
                }
            }
        }
        if (!found) {
            throw new ValidationException("Fields resourceId and configurationTemplateId are not related.");
        }

        // check if a Configuration Template Implementation with the same resourceId, configurationTemplateId already exists
        List<ConfigurationTemplateInstanceBundle> configurationTemplateInstanceBundleList = getAll(createFacetFilter(), auth).getResults();
        for (ConfigurationTemplateInstanceBundle ctiBundle : configurationTemplateInstanceBundleList) {
            if (ctiBundle.getConfigurationTemplateInstance().get("resourceId").equals(resourceId) &&
                    ctiBundle.getConfigurationTemplateInstance().get("configurationTemplateId").equals(configurationTemplateId)) {
                throw new ValidationException(String.format("There is already a Configuration Template Instance registered " +
                                "for Resource [%s] under [%s] Configuration Template",
                        resourceId, configurationTemplateId));
            }
        }
    }

    private FacetFilter createFacetFilter() {
        FacetFilter ff = new FacetFilter();
        ff.setQuantity(10000);
        ff.addFilter("published", false);
        return ff;
    }

    /**
     * Validates the user fields of the instance against the form model of its configuration template.
     * Several models share the resource type of the instances, so the generic validation cannot choose one;
     * the model is resolved through the template and passed explicitly.
     */
    private void validateAgainstTemplateModel(ConfigurationTemplateInstanceBundle bundle) {
        Map<String, Object> instance = bundle.getConfigurationTemplateInstance();
        String templateId = instance.get("configurationTemplateId").toString();
        // everything that is not a system field is the user's data and is stored under 'payload'
        @SuppressWarnings("unchecked")
        LinkedHashMap<String, Object> userFields =
                (LinkedHashMap<String, Object>) withoutNullItems(extractUserFields(instance));
        Model model = resolveTemplateModel(templateId);
        if (isLegacyModel(model)) {
            logger.warn("Skipping validation of instance for Configuration Template '{}': its model still uses the " +
                    "old payload structure", templateId);
        } else {
            // the validator expects the instance under the name of the model's single section
            String sectionName = model.getSections().getFirst().getName();
            LinkedHashMap<String, Object> wrapper = new LinkedHashMap<>();
            wrapper.put(sectionName, userFields);
            Map<?, ?> validated = modelResponseValidator.validate(wrapper, model);
            Object validatedFields = validated != null ? validated.get(sectionName) : null;
            if (validatedFields instanceof Map<?, ?> fields) {
                userFields = new LinkedHashMap<>();
                LinkedHashMap<String, Object> target = userFields;
                fields.forEach((k, v) -> target.put(String.valueOf(k), v));
            }
        }

        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        SYSTEM_FIELDS.forEach(key -> {
            if (instance.containsKey(key)) {
                result.put(key, instance.get(key));
            }
        });
        result.put(PAYLOAD, userFields);
        bundle.setConfigurationTemplateInstance(result);
    }

    // A multivalued field of the form always shows one entry, so an untouched one is submitted as [null].
    // Null items carry no data: remove them from every list, nested ones included.
    private static Object withoutNullItems(Object value) {
        if (value instanceof Map<?, ?> map) {
            LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
            map.forEach((k, v) -> copy.put(String.valueOf(k), withoutNullItems(v)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>();
            list.stream().filter(Objects::nonNull).forEach(item -> copy.add(withoutNullItems(item)));
            return copy;
        }
        return value;
    }

    // Clients send the user fields next to the system fields; an instance that already carries them
    // under 'payload' (stored instances sent back by a client, bulk imports) is accepted as is. Such an instance may
    // still hold null leftovers next to 'payload' (e.g. the old unused 'description'), which are not user fields.
    private LinkedHashMap<String, Object> extractUserFields(Map<String, Object> instance) {
        LinkedHashMap<String, Object> userFields = new LinkedHashMap<>(instance);
        SYSTEM_FIELDS.forEach(userFields::remove);
        if (userFields.get(PAYLOAD) instanceof Map<?, ?> existing &&
                userFields.entrySet().stream().allMatch(e -> PAYLOAD.equals(e.getKey()) || e.getValue() == null)) {
            LinkedHashMap<String, Object> unwrapped = new LinkedHashMap<>();
            existing.forEach((k, v) -> unwrapped.put(String.valueOf(k), v));
            return unwrapped;
        }
        return userFields;
    }

    private Model resolveTemplateModel(String templateId) {
        try {
            ConfigurationTemplateBundle template = configService.get(templateId);
            return modelService.get((String) template.getConfigurationTemplate().get("modelId"));
        } catch (ResourceException | ResourceNotFoundException e) {
            // the template (and its model) may live on another node of the federation
            return federationLinkageService.getConfigurationTemplateModel(templateId)
                    .map(map -> objectMapper.convertValue(map, Model.class))
                    .orElseThrow(() -> new ValidationException(
                            "Configuration Template '" + templateId + "' or its model was not found"));
        }
    }

    // TODO(remove): delete isLegacyModel (and its validation-skip branch and unit test) once every node has run the
    //  v6_5 configuration-template model migration; until then, models still carrying the system fields and a
    //  'payload' composite are not validated.
    // models created before instances became flat still carry the system fields and a 'payload' composite
    private boolean isLegacyModel(Model model) {
        if (model.getSections() == null || model.getSections().isEmpty()) {
            return false;
        }
        List<String> names = new ArrayList<>();
        model.getSections().forEach(section -> collectFieldNames(section, names));
        return names.stream().anyMatch(name -> "payload".equals(name) || SYSTEM_FIELDS.contains(name));
    }

    private void collectFieldNames(Section section, List<String> names) {
        if (section.getFields() != null) {
            for (UiField field : section.getFields()) {
                names.add(field.getName());
            }
        }
        if (section.getSubSections() != null) {
            section.getSubSections().forEach(sub -> collectFieldNames(sub, names));
        }
    }

    // A PUT replaces the whole instance, so a client may omit the system fields. Keep them from the stored instance.
    private void restoreSystemFields(ConfigurationTemplateInstanceBundle bundle,
                                     ConfigurationTemplateInstanceBundle existing) {
        Map<String, Object> instance = bundle.getConfigurationTemplateInstance();
        Map<String, Object> stored = existing.getConfigurationTemplateInstance();
        for (String key : List.of("resourceId", "configurationTemplateId", "nodePID")) {
            Object value = instance.get(key);
            if (value == null || value.toString().isBlank()) {
                instance.put(key, stored.get(key));
            }
        }
        instance.put("id", existing.getId());
    }

    private void requireSystemFields(ConfigurationTemplateInstanceBundle cti) {
        Map<String, Object> instance = cti.getConfigurationTemplateInstance();
        for (String key : List.of("resourceId", "configurationTemplateId")) {
            if (instance == null || instance.get(key) == null || instance.get(key).toString().isBlank()) {
                throw new ValidationException("Field '" + key + "' is mandatory");
            }
        }
    }

    //region Not-Used
    @Override
    public Paging<ConfigurationTemplateInstanceBundle> getMy(FacetFilter filter, Authentication authentication) {
        return null;
    }

    @Override
    public ConfigurationTemplateInstanceBundle verify(String id, String status, Boolean active, Authentication auth) {
        return null;
    }

    @Override
    public ConfigurationTemplateInstanceBundle setActive(String id, Boolean active, Authentication auth) {
        return null;
    }

    @Override
    public ConfigurationTemplateInstanceBundle addDraft(ConfigurationTemplateInstanceBundle bundle, Authentication auth) {
        return null;
    }

    @Override
    public ConfigurationTemplateInstanceBundle updateDraft(ConfigurationTemplateInstanceBundle bundle, Authentication auth) {
        return null;
    }

    @Override
    public void deleteDraft(ConfigurationTemplateInstanceBundle bundle) {

    }

    @Override
    public ConfigurationTemplateInstanceBundle finalizeDraft(ConfigurationTemplateInstanceBundle configurationTemplateInstanceBundle, Authentication auth) {
        return null;
    }

    @Override
    public void addBulk(List<ConfigurationTemplateInstanceBundle> resources, Authentication auth) {
        super.addBulk(resources, auth);
    }

    @Override
    public void updateBulk(List<ConfigurationTemplateInstanceBundle> resources, Authentication auth) {
        super.updateBulk(resources, auth);
    }
    //endregion
}
