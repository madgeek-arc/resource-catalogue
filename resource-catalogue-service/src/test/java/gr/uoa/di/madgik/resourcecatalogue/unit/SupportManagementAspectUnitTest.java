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

import gr.uoa.di.madgik.resourcecatalogue.controllers.registry.sqaaas.SqaaasAssessmentService;
import gr.uoa.di.madgik.resourcecatalogue.domain.AdapterBundle;
import gr.uoa.di.madgik.resourcecatalogue.manager.aspects.SupportManagementAspect;
import gr.uoa.di.madgik.resourcecatalogue.service.AdapterService;
import gr.uoa.di.madgik.resourcecatalogue.service.InteroperabilityRecordService;
import gr.uoa.di.madgik.resourcecatalogue.service.ResourceInteroperabilityRecordService;
import gr.uoa.di.madgik.resourcecatalogue.service.SecurityService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskRejectedException;
import tools.jackson.databind.JsonNode;

import java.util.concurrent.CompletableFuture;

import static gr.uoa.di.madgik.resourcecatalogue.utils.TestUtils.createAdapterBundle;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportManagementAspectUnitTest {

    private static final String REPO = "https://github.com/example/adapter";

    @Mock
    private InteroperabilityRecordService guidelineService;
    @Mock
    private AdapterService adapterService;
    @Mock
    private ResourceInteroperabilityRecordService rirService;
    @Mock
    private SecurityService securityService;
    @Mock
    private SqaaasAssessmentService sqaaasAssessmentService;

    @InjectMocks
    private SupportManagementAspect aspect;

    private AdapterBundle adapter;

    @BeforeEach
    void setUp() {
        adapter = createAdapterBundle();
        adapter.setId("adp/abc123");
        adapter.setStatus("approved");
        adapter.getAdapter().put("repository", REPO);
    }

    @Test
    void rejectedAssessmentDoesNotBlockTheNextOne() {
        when(sqaaasAssessmentService.assess(REPO, "main"))
                .thenThrow(new TaskRejectedException("queue full"))
                .thenReturn(new CompletableFuture<>());

        aspect.performSqaAssessment(adapter);
        aspect.performSqaAssessment(adapter);

        verify(sqaaasAssessmentService, times(2)).assess(REPO, "main");
    }

    @Test
    void runningAssessmentIsNotStartedAgain() {
        when(sqaaasAssessmentService.assess(REPO, "main")).thenReturn(new CompletableFuture<JsonNode>());

        aspect.performSqaAssessment(adapter);
        aspect.performSqaAssessment(adapter);

        verify(sqaaasAssessmentService, times(1)).assess(REPO, "main");
    }

    @Test
    void adapterThatIsNotApprovedIsNotAssessed() {
        adapter.setStatus("pending");

        aspect.performSqaAssessment(adapter);

        verifyNoInteractions(sqaaasAssessmentService);
    }
}
