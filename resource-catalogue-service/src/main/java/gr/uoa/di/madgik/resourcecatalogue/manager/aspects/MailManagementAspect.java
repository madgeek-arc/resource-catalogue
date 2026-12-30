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

package gr.uoa.di.madgik.resourcecatalogue.manager.aspects;

import gr.uoa.di.madgik.resourcecatalogue.domain.*;
import gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager;
import gr.uoa.di.madgik.resourcecatalogue.onboarding.OnboardingPolicy;
import gr.uoa.di.madgik.resourcecatalogue.onboarding.OnboardingPolicyService;
import gr.uoa.di.madgik.resourcecatalogue.service.EmailService;
import gr.uoa.di.madgik.resourcecatalogue.service.OrganisationService;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Profile("beyond")
@Aspect
@Component
public class MailManagementAspect {

    private static final Logger logger = LoggerFactory.getLogger(MailManagementAspect.class);

    private final OrganisationService organisationService;
    private final EmailService emailService;
    private final OnboardingPolicyService policyService;
    // the state before the verify that is being processed on this thread
    private final ThreadLocal<VerifyState> stateBeforeVerify = new ThreadLocal<>();

    /**
     * A resource's status and its Organisation's {@code templateStatus} before a {@code verify}; either is
     * {@code null} when it could not be read.
     */
    private record VerifyState(String resourceStatus, String templateStatus) {
    }

    public MailManagementAspect(OrganisationService organisationService, EmailService emailService,
                                OnboardingPolicyService policyService) {
        this.organisationService = organisationService;
        this.emailService = emailService;
        this.policyService = policyService;
    }

    /**
     * Remembers the status a resource and its Organisation's {@code templateStatus} had before the resource is
     * verified. {@code verify} is also how a resource is activated and deactivated, which changes no status and
     * must not send the onboarding mails again. A verify nested in another one restores the outer state.
     */
    @Around("execution(* gr.uoa.di.madgik.resourcecatalogue.manager.*Manager.verify(..))")
    public Object rememberStateBeforeVerify(ProceedingJoinPoint pjp) throws Throwable {
        VerifyState outer = stateBeforeVerify.get();
        stateBeforeVerify.set(readState(pjp));
        try {
            return pjp.proceed();
        } finally {
            if (outer == null) {
                stateBeforeVerify.remove();
            } else {
                stateBeforeVerify.set(outer);
            }
        }
    }

    private VerifyState readState(ProceedingJoinPoint pjp) {
        if (!(pjp.getTarget() instanceof ResourceCatalogueGenericManager<?> manager)
                || pjp.getArgs().length == 0 || !(pjp.getArgs()[0] instanceof String id)) {
            return new VerifyState(null, null);
        }
        String resourceStatus = null;
        String templateStatus = null;
        try {
            Bundle bundle = manager.get(id);
            resourceStatus = bundle.getStatus();
            if (!(bundle instanceof OrganisationBundle)
                    && bundle.getPayload().get("resourceOwner") instanceof String owner) {
                templateStatus = organisationService.get(owner, bundle.getCatalogueId()).getTemplateStatus();
            }
        } catch (RuntimeException e) {
            logger.debug("Could not read the state before verifying: {}", e.getMessage());
        }
        return new VerifyState(resourceStatus, templateStatus);
    }

    private static boolean isVerify(JoinPoint joinPoint) {
        return "verify".equals(joinPoint.getSignature().getName());
    }

    /**
     * Whether the {@code verify} being processed left the resource's status as it was, i.e. it only activated or
     * deactivated the resource. The status before is unknown outside of a verify, which is never skipped.
     */
    private boolean statusUnchangedByVerify(JoinPoint joinPoint, Bundle bundle) {
        VerifyState before = stateBeforeVerify.get();
        return isVerify(joinPoint) && before != null && before.resourceStatus() != null
                && before.resourceStatus().equals(bundle.getStatus());
    }

    /**
     * Whether a {@code review-first} resource's onboarding mails are about the Organisation's template:
     * <ul>
     *   <li>on add or finalize, while the template is not approved yet (a later resource is approved right away
     *   and gets no mail);</li>
     *   <li>on verify, when the verify changed the Organisation's {@code templateStatus}.</li>
     * </ul>
     */
    private boolean concernsTemplate(JoinPoint joinPoint, OrganisationBundle provider) {
        if (!isVerify(joinPoint)) {
            return !"approved template".equals(provider.getTemplateStatus());
        }
        VerifyState before = stateBeforeVerify.get();
        return before == null || !Objects.equals(before.templateStatus(), provider.getTemplateStatus());
    }

    /**
     * Sends the onboarding mails of a resource according to its type's onboarding policy. Under
     * {@code review-first}, a verify that leaves the template as it was sends the resource's own mails.
     */
    private void sendOnboardingMails(JoinPoint joinPoint, Bundle bundle, String resourceType) {
        if (bundle.getCatalogueId() != null) return;
        if (statusUnchangedByVerify(joinPoint, bundle)) return;
        OnboardingPolicy policy = policyService.getPolicy(resourceType);
        if (policy == OnboardingPolicy.REVIEW_NONE) return;
        OrganisationBundle provider = organisationService.get((String) bundle.getPayload().get("resourceOwner"), null);
        logger.trace("Sending Registration emails");
        if (policy == OnboardingPolicy.REVIEW_ALL) {
            emailService.sendResourceOnboardingEmails(bundle, provider);
        } else if (concernsTemplate(joinPoint, provider)) {
            emailService.sendOnboardingEmailsToProviderAdmins(provider, bundle);
        } else if (isVerify(joinPoint)) {
            emailService.sendResourceOnboardingEmails(bundle, provider);
        }
    }

    //region registration
    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.OrganisationManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.OrganisationManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "organisation")
    public void providerRegistrationEmails(final OrganisationBundle organisation) {
        logger.trace("Sending Registration emails");
        if (!organisation.getMetadata().isPublished() && organisation.getCatalogueId() == null) {
            emailService.sendOnboardingEmailsToProviderAdmins(organisation, null);
        }
    }

    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ServiceManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "service")
    public void providerRegistrationEmails(final JoinPoint joinPoint, final ServiceBundle service) {
        sendOnboardingMails(joinPoint, service, "service");
    }

    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.DatasourceManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "datasource")
    public void providerRegistrationEmails(final JoinPoint joinPoint, final DatasourceBundle datasource) {
        sendOnboardingMails(joinPoint, datasource, "datasource");
    }

    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.TrainingResourceManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "training")
    public void providerRegistrationEmails(final JoinPoint joinPoint, final TrainingResourceBundle training) {
        sendOnboardingMails(joinPoint, training, "training_resource");
    }

    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.DeployableApplicationManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "deployableApplication")
    public void providerRegistrationEmails(final JoinPoint joinPoint, final DeployableApplicationBundle deployableApplication) {
        sendOnboardingMails(joinPoint, deployableApplication, "deployable_application");
    }

    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.AdapterManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "adapter")
    public void providerRegistrationEmails(final JoinPoint joinPoint, final AdapterBundle adapter) {
        sendOnboardingMails(joinPoint, adapter, "adapter");
    }

    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.InteroperabilityRecordManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "guideline")
    public void providerRegistrationEmails(final JoinPoint joinPoint, final InteroperabilityRecordBundle guideline) {
        if (guideline.getCatalogueId() != null) return;
        if (statusUnchangedByVerify(joinPoint, guideline)) return;
        OnboardingPolicy policy = policyService.getPolicy("interoperability_record");
        if (policy == OnboardingPolicy.REVIEW_NONE) return;
        OrganisationBundle provider = organisationService.get((String) guideline.getInteroperabilityRecord().get("resourceOwner"), null);
        if (policy == OnboardingPolicy.REVIEW_FIRST && !isVerify(joinPoint) && !concernsTemplate(joinPoint, provider)) {
            return;
        }
        logger.trace("Sending Registration emails");
        emailService.sendInteroperabilityRecordOnboardingEmailsToPortalAdmins(guideline, provider);
    }

    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.CatalogueManager.verify(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.add(..))" +
            "|| execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.finalizeDraft(..))",
            returning = "catalogue")
    public void providerRegistrationEmails(final CatalogueBundle catalogue) {
        if (catalogue.getCatalogueId() != null) return;
        OrganisationBundle provider = organisationService.get((String) catalogue.getCatalogue().get("resourceOwner"), null);
        logger.trace("Sending Registration emails");
        emailService.sendCatalogueOnboardingEmailsToPortalAdmins(catalogue, provider);
    }
    //endregion

    //region other emails
    @AfterReturning(pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.OrganisationManager.add(..))",
            returning = "organisation")
    public void sendEmailsToNewlyAddedProviderAdmins(final OrganisationBundle organisation) {
        logger.trace("Sending emails to newly added Organisation Admins");
        emailService.sendEmailsToNewlyAddedProviderAdmins(organisation, null);
    }

    @AfterReturning(
            pointcut = "execution(* gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager.audit(..))",
            returning = "obj"
    )
    public void sendEmailsForBundleAuditing(final Object obj) {
        if (obj instanceof Bundle bundle) {
            logger.trace("Sending emails to Provider Admins for resource auditing");
            emailService.notifyProviderAdminsForBundleAuditing(bundle);
        }
    }
    //endregion
}
