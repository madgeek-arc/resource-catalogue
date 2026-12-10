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

package gr.uoa.di.madgik.resourcecatalogue.config.properties;

import gr.uoa.di.madgik.resourcecatalogue.config.dynamicproperties.PropertyChangeEvent;
import gr.uoa.di.madgik.resourcecatalogue.domain.ResourceTypes;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;


@ConfigurationProperties(prefix = "catalogue")
@Validated
public class CatalogueProperties {

    private static final Logger logger = LoggerFactory.getLogger(CatalogueProperties.class);

    /**
     * Catalogue Admins.
     */
    @NotNull
    @NotEmpty
    private Set<String> admins;

    /**
     * Catalogue Onboarding Team.
     */
    private Set<String> onboardingTeam;

    /**
     * Catalogue homepage.
     */
    private String homepage;

    /**
     * Catalogue login redirect uri.
     */
    @NotNull
    @NotEmpty
    private String loginRedirect;

    /**
     * Catalogue logout redirect uri.
     */
    @NotNull
    @NotEmpty
    private String logoutRedirect;

    /**
     * AARC entitlement group used to resolve role-mapping entitlement URNs.
     */
    @NotNull
    @NotEmpty
    private String entitlementGroup = "service-catalogue";

    /**
     * Catalogue resources properties
     */
    @Valid
    private Map<ResourceTypes, ResourceProperties> resources = new HashMap<>();

    /**
     * Catalogue email properties
     */
    @NestedConfigurationProperty
    private EmailProperties emails = new EmailProperties();

    /**
     * Catalogue mailer configuration properties
     */
    @NestedConfigurationProperty
    private MailerProperties mailer = new MailerProperties();

    /**
     * TypeAPI properties, used to validate PID records against their FDO profile before posting them
     * to the PID service.
     */
    @NestedConfigurationProperty
    private TypeApiProperties typeApi = new TypeApiProperties();


    public CatalogueProperties() {
    }

    @EventListener
    @Order(1)
    public void onPropertyChange(PropertyChangeEvent event) {
        if ("catalogue.admins".equals(event.getPropertyName())) {
            String newAdmins = event.getNewValue();
            if (newAdmins != null) {
                setAdmins(Arrays.stream(newAdmins.split(","))
                        .map(String::trim)
                        .collect(Collectors.toSet()));
                logger.info("Admins updated to: {}", this.admins);
            }
        }
        if ("catalogue.onboarding-team".equals(event.getPropertyName())) {
            String newOnboardingTeam = event.getNewValue();
            if (newOnboardingTeam != null) {
                setOnboardingTeam(Arrays.stream(newOnboardingTeam.split(","))
                        .map(String::trim)
                        .collect(Collectors.toSet()));
                logger.info("Onboarding Team updated to: {}", this.onboardingTeam);
            }
        }
    }

    public Set<String> getAdmins() {
        return admins;
    }

    public CatalogueProperties setAdmins(Set<String> admins) {
        this.admins = admins;
        return this;
    }

    public Set<String> getOnboardingTeam() {
        return onboardingTeam;
    }

    public CatalogueProperties setOnboardingTeam(Set<String> onboardingTeam) {
        this.onboardingTeam = onboardingTeam;
        return this;
    }

    public String getHomepage() {
        return homepage;
    }

    public CatalogueProperties setHomepage(String homepage) {
        this.homepage = homepage;
        return this;
    }

    public String getLoginRedirect() {
        return loginRedirect;
    }

    public CatalogueProperties setLoginRedirect(String loginRedirect) {
        this.loginRedirect = loginRedirect;
        return this;
    }

    public String getLogoutRedirect() {
        return logoutRedirect;
    }

    public CatalogueProperties setLogoutRedirect(String logoutRedirect) {
        this.logoutRedirect = logoutRedirect;
        return this;
    }

    public String getEntitlementGroup() {
        return entitlementGroup;
    }

    public CatalogueProperties setEntitlementGroup(String entitlementGroup) {
        this.entitlementGroup = entitlementGroup;
        return this;
    }

    public EmailProperties getEmails() {
        return emails;
    }

    public void setEmails(EmailProperties emails) {
        this.emails = emails;
    }

    public MailerProperties getMailer() {
        return mailer;
    }

    public CatalogueProperties setMailer(MailerProperties mailer) {
        this.mailer = mailer;
        return this;
    }

    public TypeApiProperties getTypeApi() {
        return typeApi;
    }

    public CatalogueProperties setTypeApi(TypeApiProperties typeApi) {
        this.typeApi = typeApi;
        return this;
    }

    public Map<ResourceTypes, ResourceProperties> getResources() {
        return resources;
    }

    public void setResources(Map<ResourceTypes, ResourceProperties> resources) {
        this.resources = resources;
    }

    public ResourceProperties getResourcePropertiesFromPrefix(String prefix) {
        for (ResourceProperties rp : resources.values()) {
            if (prefix.equals(rp.getIdPrefix())) {
                return rp;
            }
        }
        return null;
    }

    /**
     * Looks up a resource type's properties directly by its {@link ResourceTypes} key, rather than by
     * scanning for an {@code idPrefix} match. Unlike {@link #getResourcePropertiesFromPrefix}, this is
     * unambiguous even when multiple resource types share the same Handle prefix (the normal case, since
     * a Handle prefix is assigned per institution, not per resource type) — use it whenever the caller
     * already knows the resource type (e.g. from {@code getResourceTypeName()}).
     */
    public ResourceProperties getResourcePropertiesForResourceType(String resourceType) {
        return resources.get(ResourceTypes.valueOf(resourceType.toUpperCase()));
    }

    /**
     * The aggregator collection segment ({@code federation-path}) of a resource type.
     *
     * @return the path, or null if the type is null, unknown, not configured or has no path - callers treat
     * that as "not federated" and fall back to local behaviour
     */
    public String getFederationPath(String resourceType) {
        if (resourceType == null) {
            return null;
        }
        try {
            ResourceProperties rp = getResourcePropertiesForResourceType(resourceType);
            return rp != null ? rp.getFederationPath() : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public String getResourceTypeFromPrefix(String prefix) {
        for (Map.Entry<ResourceTypes, ResourceProperties> rp : resources.entrySet()) {
            if (prefix.equals(rp.getValue().getIdPrefix())) {
                return rp.getKey().toString();
            }
        }
        return null;
    }

    /**
     * Every resource type whose configured {@code idPrefix} matches {@code prefix}, unlike
     * {@link #getResourceTypeFromPrefix}, which returns only the first match by unstable map
     * iteration order - use this when the caller must disambiguate by actually checking each
     * candidate (e.g. searching each one for a matching record) rather than guessing.
     */
    public List<String> getResourceTypesFromPrefix(String prefix) {
        List<String> types = new ArrayList<>();
        for (Map.Entry<ResourceTypes, ResourceProperties> rp : resources.entrySet()) {
            if (prefix.equals(rp.getValue().getIdPrefix())) {
                types.add(rp.getKey().toString());
            }
        }
        return types;
    }
}
