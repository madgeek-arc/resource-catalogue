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

import gr.uoa.di.madgik.resourcecatalogue.domain.AdapterBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.InteroperabilityRecordBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.OrganisationBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.ServiceBundle;
import gr.uoa.di.madgik.resourcecatalogue.manager.aspects.MailManagementAspect;
import gr.uoa.di.madgik.resourcecatalogue.onboarding.OnboardingPolicy;
import gr.uoa.di.madgik.resourcecatalogue.onboarding.OnboardingPolicyService;
import gr.uoa.di.madgik.resourcecatalogue.service.EmailService;
import gr.uoa.di.madgik.resourcecatalogue.service.OrganisationService;
import gr.uoa.di.madgik.resourcecatalogue.manager.ResourceCatalogueGenericManager;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static gr.uoa.di.madgik.resourcecatalogue.utils.TestUtils.createAdapterBundle;
import static gr.uoa.di.madgik.resourcecatalogue.utils.TestUtils.createInteroperabilityRecordBundle;
import static gr.uoa.di.madgik.resourcecatalogue.utils.TestUtils.createOrganisationBundle;
import static gr.uoa.di.madgik.resourcecatalogue.utils.TestUtils.createServiceBundle;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class MailManagementAspectUnitTest {

    private static final String OWNER_ID = "11.1111/abc123";

    @Mock
    private OrganisationService organisationService;
    @Mock
    private EmailService emailService;
    @Mock
    private OnboardingPolicyService policyService;

    private MailManagementAspect aspect;
    private OrganisationBundle organisation;
    private ServiceBundle service;

    @BeforeEach
    void setUp() {
        aspect = new MailManagementAspect(organisationService, emailService, policyService);
        organisation = createOrganisationBundle();
        organisation.setTemplateStatus("no template status");
        service = createServiceBundle();
        service.setCatalogueId(null);
        service.getService().put("resourceOwner", OWNER_ID);
        lenient().when(organisationService.get(OWNER_ID, null)).thenReturn(organisation);
    }

    private static JoinPoint joinPoint(String method) {
        JoinPoint joinPoint = mock(JoinPoint.class);
        Signature signature = mock(Signature.class);
        lenient().when(joinPoint.getSignature()).thenReturn(signature);
        lenient().when(signature.getName()).thenReturn(method);
        return joinPoint;
    }

    private void policy(OnboardingPolicy policy) {
        lenient().when(policyService.getPolicy("service")).thenReturn(policy);
        lenient().when(policyService.isReviewFirst("service")).thenReturn(policy == OnboardingPolicy.REVIEW_FIRST);
    }

    @Test
    void noneSendsNoApprovalMails() {
        policy(OnboardingPolicy.REVIEW_NONE);

        aspect.providerRegistrationEmails(joinPoint("add"), service);

        verifyNoInteractions(emailService);
    }

    @Test
    void allSendsMailsAboutTheResourceItself() {
        policy(OnboardingPolicy.REVIEW_ALL);

        aspect.providerRegistrationEmails(joinPoint("add"), service);

        verify(emailService).sendResourceOnboardingEmails(service, organisation);
    }

    @Test
    void templateFirstKeepsTheTemplateMails() {
        policy(OnboardingPolicy.REVIEW_FIRST);

        aspect.providerRegistrationEmails(joinPoint("add"), service);

        verify(emailService).sendOnboardingEmailsToProviderAdmins(organisation, service);
    }

    @Test
    void catalogueOwnedResourcesSendNoMails() {
        policy(OnboardingPolicy.REVIEW_ALL);
        service.setCatalogueId("some-catalogue");

        aspect.providerRegistrationEmails(joinPoint("add"), service);

        verifyNoInteractions(emailService);
    }

    @Test
    void reviewFirstMailsTheTemplateWhileItIsPending() {
        policy(OnboardingPolicy.REVIEW_FIRST);
        organisation.setTemplateStatus("pending template");

        aspect.providerRegistrationEmails(joinPoint("add"), service);

        verify(emailService).sendOnboardingEmailsToProviderAdmins(organisation, service);
    }

    @Test
    void reviewFirstSendsNoMailForAResourceAddedAfterTheTemplateIsApproved() {
        policy(OnboardingPolicy.REVIEW_FIRST);
        organisation.setTemplateStatus("approved template");

        aspect.providerRegistrationEmails(joinPoint("add"), service);
        aspect.providerRegistrationEmails(joinPoint("finalizeDraft"), service);

        verifyNoInteractions(emailService);
    }

    @Test
    void reviewFirstStillMailsTheTemplatesApproval() {
        policy(OnboardingPolicy.REVIEW_FIRST);
        // verify has already moved the Organisation to 'approved template' when the mail is sent
        organisation.setTemplateStatus("approved template");

        aspect.providerRegistrationEmails(joinPoint("verify"), service);

        verify(emailService).sendOnboardingEmailsToProviderAdmins(organisation, service);
    }

    @Test
    void reviewAllMailsEveryResourceEvenAfterATemplateWasApproved() {
        policy(OnboardingPolicy.REVIEW_ALL);
        organisation.setTemplateStatus("approved template");

        aspect.providerRegistrationEmails(joinPoint("add"), service);

        verify(emailService).sendResourceOnboardingEmails(service, organisation);
    }

    @Test
    void guidelinesAreMailedUnlessReviewNoneOrALaterReviewFirstResource() {
        InteroperabilityRecordBundle guideline = createInteroperabilityRecordBundle();
        guideline.setCatalogueId(null);
        guideline.getInteroperabilityRecord().put("resourceOwner", OWNER_ID);
        organisation.setTemplateStatus("approved template");

        lenient().when(policyService.getPolicy("interoperability_record")).thenReturn(OnboardingPolicy.REVIEW_ALL);
        aspect.providerRegistrationEmails(joinPoint("add"), guideline);
        verify(emailService).sendInteroperabilityRecordOnboardingEmailsToPortalAdmins(guideline, organisation);

        org.mockito.Mockito.clearInvocations(emailService);
        lenient().when(policyService.getPolicy("interoperability_record")).thenReturn(OnboardingPolicy.REVIEW_FIRST);
        aspect.providerRegistrationEmails(joinPoint("add"), guideline);
        verifyNoInteractions(emailService);

        aspect.providerRegistrationEmails(joinPoint("verify"), guideline);
        verify(emailService).sendInteroperabilityRecordOnboardingEmailsToPortalAdmins(guideline, organisation);
    }

    @Test
    void adaptersFollowTheirOwnPolicy() {
        AdapterBundle adapter = createAdapterBundle();
        adapter.setCatalogueId(null);
        adapter.getAdapter().put("resourceOwner", OWNER_ID);

        lenient().when(policyService.getPolicy("adapter")).thenReturn(OnboardingPolicy.REVIEW_NONE);
        aspect.providerRegistrationEmails(joinPoint("add"), adapter);
        verifyNoInteractions(emailService);

        lenient().when(policyService.getPolicy("adapter")).thenReturn(OnboardingPolicy.REVIEW_ALL);
        aspect.providerRegistrationEmails(joinPoint("add"), adapter);
        verify(emailService).sendResourceOnboardingEmails(adapter, organisation);

        org.mockito.Mockito.clearInvocations(emailService);
        lenient().when(policyService.getPolicy("adapter")).thenReturn(OnboardingPolicy.REVIEW_FIRST);
        aspect.providerRegistrationEmails(joinPoint("add"), adapter);
        verify(emailService).sendOnboardingEmailsToProviderAdmins(organisation, adapter);

        org.mockito.Mockito.clearInvocations(emailService);
        organisation.setTemplateStatus("approved template");
        aspect.providerRegistrationEmails(joinPoint("add"), adapter);
        verifyNoInteractions(emailService);

        aspect.providerRegistrationEmails(joinPoint("verify"), adapter);
        verify(emailService).sendOnboardingEmailsToProviderAdmins(organisation, adapter);
    }

    @Test
    @SuppressWarnings("unchecked")
    void activatingAResourceThroughVerifySendsNoOnboardingMail() throws Throwable {
        policy(OnboardingPolicy.REVIEW_ALL);
        service.setStatus("approved");
        ResourceCatalogueGenericManager<ServiceBundle> manager = mock(ResourceCatalogueGenericManager.class);
        ServiceBundle before = createServiceBundle();
        before.setStatus("approved");
        lenient().when(manager.get("id")).thenReturn(before);
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        lenient().when(pjp.getTarget()).thenReturn(manager);
        lenient().when(pjp.getArgs()).thenReturn(new Object[]{"id", "approved", true, null});
        lenient().when(pjp.proceed()).thenAnswer(invocation -> {
            aspect.providerRegistrationEmails(joinPoint("verify"), service);
            return service;
        });

        aspect.rememberStateBeforeVerify(pjp);

        verifyNoInteractions(emailService);
    }

    @Test
    @SuppressWarnings("unchecked")
    void approvingAPendingResourceThroughVerifySendsTheMail() throws Throwable {
        policy(OnboardingPolicy.REVIEW_ALL);
        service.setStatus("approved");
        ResourceCatalogueGenericManager<ServiceBundle> manager = mock(ResourceCatalogueGenericManager.class);
        ServiceBundle before = createServiceBundle();
        before.setStatus("pending");
        lenient().when(manager.get("id")).thenReturn(before);
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        lenient().when(pjp.getTarget()).thenReturn(manager);
        lenient().when(pjp.getArgs()).thenReturn(new Object[]{"id", "approved", true, null});
        lenient().when(pjp.proceed()).thenAnswer(invocation -> {
            aspect.providerRegistrationEmails(joinPoint("verify"), service);
            return service;
        });

        aspect.rememberStateBeforeVerify(pjp);

        verify(emailService).sendResourceOnboardingEmails(service, organisation);
    }

    /**
     * Runs {@code advice} inside a verify of a resource whose status was {@code statusBefore}, while its
     * Organisation's templateStatus was {@code templateBefore}. {@code duringVerify} runs before the advice.
     */
    @SuppressWarnings("unchecked")
    private void verifyThrough(String statusBefore, String templateBefore, Runnable duringVerify, Runnable advice)
            throws Throwable {
        organisation.setTemplateStatus(templateBefore);
        ResourceCatalogueGenericManager<ServiceBundle> manager = mock(ResourceCatalogueGenericManager.class);
        ServiceBundle before = createServiceBundle();
        before.setCatalogueId(null);
        before.getService().put("resourceOwner", OWNER_ID);
        before.setStatus(statusBefore);
        lenient().when(manager.get("id")).thenReturn(before);
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        lenient().when(pjp.getTarget()).thenReturn(manager);
        lenient().when(pjp.getArgs()).thenReturn(new Object[]{"id", service.getStatus(), true, null});
        lenient().when(pjp.proceed()).thenAnswer(invocation -> {
            duringVerify.run();
            advice.run();
            return service;
        });
        aspect.rememberStateBeforeVerify(pjp);
    }

    @Test
    void reviewFirstRejectingALaterResourceSendsItsOwnMailNotTheTemplateMail() throws Throwable {
        policy(OnboardingPolicy.REVIEW_FIRST);
        service.setStatus("rejected");

        verifyThrough("approved", "approved template", () -> { },
                () -> aspect.providerRegistrationEmails(joinPoint("verify"), service));

        verify(emailService).sendResourceOnboardingEmails(service, organisation);
        verify(emailService, never()).sendOnboardingEmailsToProviderAdmins(any(), any());
    }

    @Test
    void reviewFirstVerifyingTheTemplateMailsTheTemplate() throws Throwable {
        policy(OnboardingPolicy.REVIEW_FIRST);
        service.setStatus("approved");

        verifyThrough("pending", "pending template", () -> organisation.setTemplateStatus("approved template"),
                () -> aspect.providerRegistrationEmails(joinPoint("verify"), service));

        verify(emailService).sendOnboardingEmailsToProviderAdmins(organisation, service);
        verify(emailService, never()).sendResourceOnboardingEmails(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aNestedVerifyKeepsTheOuterState() throws Throwable {
        policy(OnboardingPolicy.REVIEW_ALL);
        service.setStatus("approved");
        ResourceCatalogueGenericManager<ServiceBundle> innerManager = mock(ResourceCatalogueGenericManager.class);
        ServiceBundle innerBefore = createServiceBundle();
        innerBefore.setStatus("pending");
        lenient().when(innerManager.get("inner")).thenReturn(innerBefore);
        ProceedingJoinPoint inner = mock(ProceedingJoinPoint.class);
        lenient().when(inner.getTarget()).thenReturn(innerManager);
        lenient().when(inner.getArgs()).thenReturn(new Object[]{"inner", "approved", true, null});

        // the outer resource was already approved: the outer verify only (de)activates it
        verifyThrough("approved", "no template status", () -> {
                    try {
                        aspect.rememberStateBeforeVerify(inner);
                    } catch (Throwable e) {
                        throw new IllegalStateException(e);
                    }
                },
                () -> aspect.providerRegistrationEmails(joinPoint("verify"), service));

        verifyNoInteractions(emailService);
    }
}
