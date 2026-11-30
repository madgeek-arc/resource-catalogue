package gr.uoa.di.madgik.resourcecatalogue.service;

import gr.uoa.di.madgik.resourcecatalogue.domain.Bundle;
import org.springframework.security.core.Authentication;

import java.util.List;

public interface TemplateOnboardingService {

    /**
     * Get an EOSC Provider's Service Template, if exists, else return null
     *
     * @param providerId Provider ID
     * @param auth       Authentication
     * @return {@link Bundle}
     */
    Bundle getTemplate(String providerId, Authentication auth);

    /**
     * Get every unpublished resource of this type owned by the Provider that is pending approval, whatever the
     * type's onboarding policy.
     *
     * @param providerId Provider ID
     * @param auth       Authentication
     * @return the pending resources, empty if there are none
     */
    List<Bundle> getPendingResources(String providerId, Authentication auth);
}
