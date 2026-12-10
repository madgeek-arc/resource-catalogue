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

package gr.uoa.di.madgik.resourcecatalogue.controllers.registry;

import gr.uoa.di.madgik.catalogue.domain.Model;
import gr.uoa.di.madgik.catalogue.domain.Section;
import gr.uoa.di.madgik.catalogue.domain.UiField;
import gr.uoa.di.madgik.catalogue.exception.ValidationException;
import gr.uoa.di.madgik.catalogue.service.ModelService;
import gr.uoa.di.madgik.registry.annotation.BrowseParameters;
import gr.uoa.di.madgik.registry.domain.FacetFilter;
import gr.uoa.di.madgik.registry.domain.Paging;
import gr.uoa.di.madgik.registry.exception.ResourceException;
import gr.uoa.di.madgik.registry.exception.ResourceNotFoundException;
import gr.uoa.di.madgik.resourcecatalogue.annotations.BrowseCatalogue;
import gr.uoa.di.madgik.resourcecatalogue.config.NodeProperties;
import gr.uoa.di.madgik.resourcecatalogue.domain.ConfigurationTemplateBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.Vocabulary;
import gr.uoa.di.madgik.resourcecatalogue.service.ConfigurationTemplateInstanceService;
import gr.uoa.di.madgik.resourcecatalogue.service.ConfigurationTemplateService;
import gr.uoa.di.madgik.resourcecatalogue.service.FederationLinkageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Profile("beyond")
@RestController
@RequestMapping(path = "configurationTemplate", produces = {MediaType.APPLICATION_JSON_VALUE})
@Tag(name = "configuration template")
public class ConfigurationTemplateController {

    private static final Logger logger = LoggerFactory.getLogger(ConfigurationTemplateController.class);

    private final ConfigurationTemplateService service;
    private final ConfigurationTemplateInstanceService instanceService;
    private final ModelService modelService;
    private final NodeProperties nodeProperties;
    private final FederationLinkageService federationLinkageService;

    public ConfigurationTemplateController(ConfigurationTemplateService service,
                                           ConfigurationTemplateInstanceService instanceService,
                                           ModelService modelService,
                                           NodeProperties nodeProperties,
                                           FederationLinkageService federationLinkageService) {
        this.service = service;
        this.instanceService = instanceService;
        this.modelService = modelService;
        this.nodeProperties = nodeProperties;
        this.federationLinkageService = federationLinkageService;
    }

    @Operation(summary = "Returns the Configuration Template with the given id.")
    @GetMapping(path = "{prefix}/{suffix}")
    public ResponseEntity<?> get(@PathVariable String prefix,
                                 @PathVariable String suffix) {
        String id = prefix + "/" + suffix;
        ConfigurationTemplateBundle bundle = service.get(id);
        return new ResponseEntity<>(bundle.getConfigurationTemplate(), HttpStatus.OK);
    }

    @Operation(summary = "Returns the Model for the given Configuration Template id.")
    @GetMapping(path = "{prefix}/{suffix}/model")
    public ResponseEntity<?> getModelByConfigurationTemplateId(@PathVariable String prefix,
                                                               @PathVariable String suffix,
                                                               @RequestParam(required = false, defaultValue = "false")
                                                               boolean federation) {
        String id = prefix + "/" + suffix;
        try {
            ConfigurationTemplateBundle bundle = service.get(id);
            String modelId = (String) bundle.getConfigurationTemplate().get("modelId");
            return ResponseEntity.ok(modelService.get(modelId));
        } catch (ResourceException | ResourceNotFoundException e) {
            if (federation) {
                return federationLinkageService.getConfigurationTemplateModel(id)
                        .<ResponseEntity<?>>map(ResponseEntity::ok)
                        .orElseThrow(() -> e);
            }
            throw e;
        }
    }

    @GetMapping(path = "bundle/{prefix}/{suffix}")
    @PreAuthorize("@securityService.hasReadAccess()")
    public ResponseEntity<ConfigurationTemplateBundle> getBundle(@PathVariable String prefix,
                                                                 @PathVariable String suffix) {
        String id = prefix + "/" + suffix;
        ConfigurationTemplateBundle bundle = service.get(id);
        return new ResponseEntity<>(bundle, HttpStatus.OK);
    }

    @Operation(summary = "Get a list of Configuration Templates based on a list of filters.")
    @BrowseParameters
    @BrowseCatalogue
    @GetMapping(path = "all")
    public ResponseEntity<Paging<?>> getAll(@Parameter(hidden = true)
                                            @RequestParam MultiValueMap<String, Object> params,
                                            @Parameter(hidden = true) Authentication auth) {
        FacetFilter ff = FacetFilter.from(params);
        ff.addFilter("published", false);
        ff.addFilter("draft", false);
        Paging<ConfigurationTemplateBundle> paging = service.getAll(ff, auth);
        return ResponseEntity.ok(paging.map(ConfigurationTemplateBundle::getConfigurationTemplate));
    }

    @BrowseParameters
    @BrowseCatalogue
    @GetMapping(path = "bundle/all")
    @PreAuthorize("@securityService.hasReadAccess()")
    public ResponseEntity<Paging<ConfigurationTemplateBundle>> getAllBundles(@Parameter(hidden = true)
                                                                             @RequestParam MultiValueMap<String, Object> params) {
        FacetFilter ff = FacetFilter.from(params);
        ff.addFilter("published", false);
        ff.addFilter("draft", false);
        Paging<ConfigurationTemplateBundle> paging = service.getAll(ff);
        return ResponseEntity.ok(paging);
    }

    @Deprecated
    @Operation(summary = "Adds a new Configuration Template.", deprecated = true)
    @PostMapping()
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public ResponseEntity<?> add(@RequestBody LinkedHashMap<String, Object> ct,
                                 @Parameter(hidden = true) Authentication auth) {
        ConfigurationTemplateBundle bundle = new ConfigurationTemplateBundle();
        bundle.setConfigurationTemplate(ct);
        ConfigurationTemplateBundle ret = service.add(bundle, auth);
        logger.info("Added Configuration Template with id '{}'", bundle.getId());
        return new ResponseEntity<>(ret.getConfigurationTemplate(), HttpStatus.CREATED);
    }

    @Operation(summary = "Creates a Model and a Configuration Template in a single request. "
            + "The model must be of resourceType 'configuration_template_instance'.")
    @PostMapping(path = "/{irPrefix}/{irSuffix}/withModel")
    @PreAuthorize("@securityService.hasWriteAccess() or @securityService.isInteroperabilityRecordAdmin(#auth, #irPrefix+'/'+#irSuffix)")
    public ResponseEntity<?> addWithModel(@RequestBody Model model,
                                          @PathVariable String irPrefix,
                                          @PathVariable String irSuffix,
                                          @Parameter(hidden = true) Authentication auth) {
        if (!"configuration_template_instance".equals(model.getResourceType())) {
            throw new ValidationException("Model resourceType must be 'configuration_template_instance'");
        }
        validateModelFieldNames(model);
        model.setId(null); // always generated, a client-supplied (or blank) id would break the model
        String interoperabilityRecordId = irPrefix + "/" + irSuffix;
        Model savedModel = modelService.add(model);
        try {
            LinkedHashMap<String, Object> ct = buildConfigurationTemplate(interoperabilityRecordId, savedModel);
            ConfigurationTemplateBundle bundle = new ConfigurationTemplateBundle();
            bundle.setConfigurationTemplate(ct);
            ConfigurationTemplateBundle ret = service.add(bundle, auth);
            logger.info("Added Configuration Template '{}' with Model '{}'", ret.getId(), savedModel.getId());
            return new ResponseEntity<>(ret.getConfigurationTemplate(), HttpStatus.CREATED);
        } catch (Exception e) {
            modelService.delete(savedModel.getId());
            throw e;
        }
    }

    @PostMapping(path = "/addBulk")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public void addBulk(@RequestBody List<ConfigurationTemplateBundle> ctList,
                        @Parameter(hidden = true) Authentication auth) {
        service.addBulk(ctList, auth);
    }

    @Deprecated
    @Operation(summary = "Updates the Configuration Template with the given id.", deprecated = true)
    @PutMapping()
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public ResponseEntity<?> update(@RequestBody LinkedHashMap<String, Object> ct,
                                    @RequestParam(required = false) String comment,
                                    @Parameter(hidden = true) Authentication auth) {
        String id = ct.get("id").toString();
        ConfigurationTemplateBundle bundle = service.get(id);
        bundle.setConfigurationTemplate(ct);
        bundle = service.update(bundle, comment, auth);
        logger.info("Updated the Configuration Template with id '{}'", ct.get("id"));
        return new ResponseEntity<>(bundle.getConfigurationTemplate(), HttpStatus.OK);
    }

    @Operation(summary = "Updates a Model and its corresponding Configuration Template in a single request, "
            + "propagating name and description from the model to the Configuration Template.")
    @PutMapping(path = "/{irPrefix}/{irSuffix}/withModel")
    @PreAuthorize("@securityService.hasWriteAccess() or @securityService.isInteroperabilityRecordAdmin(#auth, #irPrefix+'/'+#irSuffix)")
    public ResponseEntity<?> updateWithModel(@RequestBody Model model,
                                             @PathVariable String irPrefix,
                                             @PathVariable String irSuffix,
                                             @RequestParam(required = false) String comment,
                                             @Parameter(hidden = true) Authentication auth) {
        validateModelFieldNames(model);
        Model updatedModel = modelService.update(model.getId(), model);
        FacetFilter ff = new FacetFilter();
        ff.addFilter("model_id", model.getId());
        Paging<ConfigurationTemplateBundle> paging = service.getAll(ff);
        if (paging.getResults().isEmpty()) {
            throw new ResourceNotFoundException("No Configuration Template found for model id: " + updatedModel.getId());
        }
        ConfigurationTemplateBundle bundle = paging.getResults().getFirst();
        if (!instanceService.getByConfigurationTemplateId(bundle.getId()).isEmpty()) {
            throw new ValidationException("Cannot update: Configuration Template '" + bundle.getId()
                    + "' has registered instances. Remove them before updating the model.");
        }
        bundle.getConfigurationTemplate().put("name", updatedModel.getName());
        bundle.getConfigurationTemplate().put("description", updatedModel.getDescription());
        bundle = service.update(bundle, comment, auth);
        logger.info("Updated Configuration Template '{}' with Model '{}'", bundle.getId(), updatedModel.getId());
        return new ResponseEntity<>(bundle.getConfigurationTemplate(), HttpStatus.OK);
    }

    @Deprecated
    @Operation(summary = "Deletes the Configuration Template with the given id.", deprecated = true)
    @DeleteMapping(path = "{prefix}/{suffix}")
    @PreAuthorize("hasRole('ROLE_ADMIN')")
    public ResponseEntity<?> delete(@PathVariable String prefix,
                                    @PathVariable String suffix,
                                    @SuppressWarnings("unused") @Parameter(hidden = true) Authentication auth) {
        String id = prefix + "/" + suffix;
        ConfigurationTemplateBundle bundle = service.get(id);

        service.delete(bundle);
        logger.info("Deleted the Configuration Template with id '{}'", bundle.getId());
        return new ResponseEntity<>(bundle.getConfigurationTemplate(), HttpStatus.OK);
    }

    @Operation(summary = "Deletes a Configuration Template and its corresponding Model in a single request.")
    @DeleteMapping(path = "{prefix}/{suffix}/withModel")
    @PreAuthorize("hasAnyRole('ROLE_ADMIN', 'ROLE_EPOT') or @securityService.isConfigurationTemplateAdmin(#auth, #prefix+'/'+#suffix)")
    public ResponseEntity<?> deleteWithModel(@PathVariable String prefix,
                                             @PathVariable String suffix,
                                             @SuppressWarnings("unused") @Parameter(hidden = true) Authentication auth) {
        String id = prefix + "/" + suffix;
        ConfigurationTemplateBundle bundle = service.get(id);
        if (!instanceService.getByConfigurationTemplateId(bundle.getId()).isEmpty()) {
            throw new ValidationException("Cannot delete: Configuration Template '" + bundle.getId()
                    + "' has registered instances. Remove them before deleting.");
        }
        String modelId = (String) bundle.getConfigurationTemplate().get("modelId");
        modelService.delete(modelId);
        service.delete(bundle);
        logger.info("Deleted Configuration Template '{}' with Model '{}'", bundle.getId(), modelId);
        return new ResponseEntity<>(bundle.getConfigurationTemplate(), HttpStatus.OK);
    }

    @Operation(summary = "Returns all Configuration Templates of an Interoperability Record.")
    @BrowseParameters
    @GetMapping(path = "/getAllByInteroperabilityRecordId/{prefix}/{suffix}")
    public ResponseEntity<Paging<?>> getAllByInteroperabilityRecordId(@PathVariable String prefix,
                                                                      @PathVariable String suffix,
                                                                      @RequestParam(required = false, defaultValue = "false")
                                                                      boolean federation,
                                                                      @Parameter(hidden = true)
                                                                      @RequestParam MultiValueMap<String, Object> params) {
        String interoperabilityRecordId = prefix + "/" + suffix;
        params.remove("federation");
        // TODO: two refactoring paths are under consideration for this endpoint, not yet decided:
        //  1. Fold it into /all: interoperability_record_id is already an indexed, filterable
        //     field there, so this could become all?interoperability_record_id=X&federation=...
        //     instead of a dedicated path.
        //  2. Revert to accepting interoperability_record_id as a request param instead of a
        //     path variable (the shape this endpoint had before this change).
        Paging<ConfigurationTemplateBundle> paging = service.getAllByInteroperabilityRecordId(params, interoperabilityRecordId);
        if (federation && paging.getResults().isEmpty()) {
            Paging<Map<String, Object>> federated =
                    federationLinkageService.getConfigurationTemplatesByInteroperabilityRecordId(interoperabilityRecordId);
            if (!federated.getResults().isEmpty()) {
                return ResponseEntity.ok(federated);
            }
        }
        return ResponseEntity.ok(paging);
    }

    @Operation(summary = "Returns all Configuration Template Bundles of a specific Interoperability Record,"
            + " accessible to organisation admins of that Interoperability Record.")
    @GetMapping(path = "/bundle/getAllByInteroperabilityRecordId/{prefix}/{suffix}")
    @PreAuthorize("@securityService.hasReadAccess() or @securityService.isInteroperabilityRecordAdmin(#auth, #prefix+'/'+#suffix)")
    public ResponseEntity<List<ConfigurationTemplateBundle>> getAllBundlesByInteroperabilityRecordId(@PathVariable String prefix,
                                                                                                     @PathVariable String suffix,
                                                                                                     @Parameter(hidden = true) Authentication auth) {
        Paging<ConfigurationTemplateBundle> paging = service.getAllByInteroperabilityRecordId(null, prefix + "/" + suffix);
        return ResponseEntity.ok(paging.getResults());
    }

    @Operation(summary = "Returns a mapping of Interoperability Record ID to Configuration Template list.")
    @BrowseParameters
    @GetMapping(path = "/interoperabilityRecordIdToConfigurationTemplateListMap")
    public Map<String, List<String>> interoperabilityRecordIdToConfigurationTemplateListMap() {
        return service.getInteroperabilityRecordIdToConfigurationTemplateListMap();
    }

    //extras
    @Operation(summary = "Returns all the available Monitoring serviceTypes")
    @GetMapping(path = "/monitoring/serviceTypes", produces = {MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<List<Vocabulary>> getAvailableServiceTypes() {
        return new ResponseEntity<>(service.getAvailableServiceTypes(), HttpStatus.OK);
    }

    //helper
    // Instances are stored as {id, resourceId, ..., payload: {...userFields}}; the sections/subsections of the
    // model only group fields in the UI. So the top-level field names of all (sub)sections end up as sibling
    // keys of the same 'payload' object and must not clash with each other (nor with the reserved names).
    private static final Set<String> RESERVED_FIELD_NAMES =
            Set.of("id", "resourceId", "configurationTemplateId", "nodePID", "catalogueId", "payload");

    private void validateModelFieldNames(Model model) {
        if (isBlankText(model.getName())) {
            throw new ValidationException("Field 'name' is mandatory");
        }
        if (isBlankText(model.getDescription())) {
            throw new ValidationException("Field 'description' is mandatory");
        }
        normaliseSections(model);
        Set<String> seen = new HashSet<>();
        if (model.getSections() != null) {
            for (Section section : model.getSections()) {
                collectFieldNames(section, seen);
            }
        }
    }

    // The instance validation reads the instance under the name of the model's only section and only looks at
    // fields placed in its subsections, so enforce that shape server-side.
    private void normaliseSections(Model model) {
        if (model.getSections() == null || model.getSections().size() != 1) {
            throw new ValidationException("The model must have exactly one section");
        }
        Section section = model.getSections().getFirst();
        if (!"configurationTemplateInstance".equals(section.getName())) {
            throw new ValidationException("The name of the model's section must be 'configurationTemplateInstance'");
        }
        if (section.getFields() != null && !section.getFields().isEmpty()) {
            throw new ValidationException("Fields must be placed inside subsections");
        }
        if (section.getSubSections() == null) {
            section.setSubSections(new ArrayList<>());
        }
    }

    // the description comes from a rich-text editor, so an "empty" value can still be '<p>&nbsp;</p>'
    private static boolean isBlankText(String html) {
        return html == null || html.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").isBlank();
    }

    private void collectFieldNames(Section section, Set<String> seen) {
        if (section.getFields() != null) {
            for (UiField field : section.getFields()) {
                String name = field.getName() != null ? field.getName() : field.getId();
                if (name == null || name.isBlank()) {
                    throw new ValidationException("Every field of the model must have a name");
                }
                if (RESERVED_FIELD_NAMES.contains(name)) {
                    throw new ValidationException(String.format("Field name '%s' is reserved. Reserved names: %s",
                            name, RESERVED_FIELD_NAMES));
                }
                if (!seen.add(name)) {
                    throw new ValidationException(String.format("Field name '%s' is used more than once. " +
                            "Field names must be unique across all sections and subsections", name));
                }
            }
        }
        if (section.getSubSections() != null) {
            for (Section sub : section.getSubSections()) {
                collectFieldNames(sub, seen);
            }
        }
    }

    private LinkedHashMap<String, Object> buildConfigurationTemplate(String interoperabilityRecordId, Model model) {
        LinkedHashMap<String, Object> ct = new LinkedHashMap<>();
        ct.put("interoperabilityRecordId", interoperabilityRecordId);
        ct.put("modelId", model.getId());
        ct.put("name", model.getName());
        ct.put("description", model.getDescription());
        ct.put("nodePID", nodeProperties.getPid().getValue());
        return ct;
    }
}