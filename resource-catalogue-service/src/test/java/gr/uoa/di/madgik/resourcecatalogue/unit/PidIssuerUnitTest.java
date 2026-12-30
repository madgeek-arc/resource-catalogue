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
import gr.uoa.di.madgik.resourcecatalogue.domain.ServiceBundle;
import gr.uoa.di.madgik.resourcecatalogue.manager.pids.PidIssuer;
import gr.uoa.di.madgik.resourcecatalogue.manager.pids.PidRecordValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;

import java.util.ArrayList;
import java.util.List;

import static gr.uoa.di.madgik.resourcecatalogue.utils.TestUtils.createServiceBundle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@ExtendWith(MockitoExtension.class)
class PidIssuerUnitTest {

    @Mock
    private CatalogueProperties properties;
    @Mock
    private PidRecordValidator pidRecordValidator;

    @Test
    void asyncPostsAreHandedToThePidExecutor() {
        List<Runnable> submitted = new ArrayList<>();
        TaskExecutor executor = submitted::add;
        PidIssuer issuer = new PidIssuer(properties, pidRecordValidator, executor);

        issuer.postPIDAsync(service("first"), "service", null);
        issuer.postPIDAsync(service("second"), "service", null);

        assertThat(submitted).hasSize(2);
    }

    @Test
    void aRejectedPostDoesNotFailTheCaller() {
        TaskExecutor full = task -> {
            throw new TaskRejectedException("queue full");
        };
        PidIssuer issuer = new PidIssuer(properties, pidRecordValidator, full);

        assertThatCode(() -> issuer.postPIDAsync(service("id"), "service", null)).doesNotThrowAnyException();
    }

    @Test
    void aFailingPostIsLoggedNotThrown() {
        // properties are not stubbed, so postPID fails inside the task
        PidIssuer issuer = new PidIssuer(properties, pidRecordValidator, Runnable::run);

        assertThatCode(() -> issuer.postPIDAsync(service("id"), "service", null)).doesNotThrowAnyException();
    }

    private static ServiceBundle service(String id) {
        ServiceBundle service = createServiceBundle();
        service.setId(id);
        return service;
    }
}
