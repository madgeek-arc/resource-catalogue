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

package gr.uoa.di.madgik.resourcecatalogue.controllers;

import com.sun.net.httpserver.HttpServer;
import gr.uoa.di.madgik.resourcecatalogue.config.UserspaceStatisticsProperties;
import gr.uoa.di.madgik.resourcecatalogue.domain.Identifiers;
import gr.uoa.di.madgik.resourcecatalogue.domain.ServiceBundle;
import gr.uoa.di.madgik.resourcecatalogue.manager.UserspaceStatisticsManager;
import gr.uoa.di.madgik.resourcecatalogue.service.DatasourceService;
import gr.uoa.di.madgik.resourcecatalogue.service.OrganisationService;
import gr.uoa.di.madgik.resourcecatalogue.service.PublicResourceService;
import gr.uoa.di.madgik.resourcecatalogue.service.ServiceService;
import gr.uoa.di.madgik.resourcecatalogue.service.StatisticsService;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Checks the HTTP error responses of the usage endpoints, with a Userspace that always fails.
 */
class StatisticsControllerUnitTest {

    private HttpServer userspace;
    private MockMvc mockMvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws IOException {
        userspace = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        userspace.createContext("/", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        userspace.start();

        UserspaceStatisticsProperties properties = new UserspaceStatisticsProperties();
        properties.setUrl("http://127.0.0.1:" + userspace.getAddress().getPort() + "/internal");
        properties.setToken("secret");
        ServiceBundle bundle = new ServiceBundle();
        Identifiers identifiers = new Identifiers();
        identifiers.setPid("21.15124/abc");
        bundle.setIdentifiers(identifiers);
        ServiceService serviceService = mock(ServiceService.class);
        when(serviceService.getOrElseReturnNull("a/b")).thenReturn(bundle);
        UserspaceStatisticsManager manager = new UserspaceStatisticsManager(properties, serviceService,
                mock(DatasourceService.class), mock(OrganisationService.class), mock(PublicResourceService.class),
                mock(PublicResourceService.class), WebClient.builder());

        mockMvc = MockMvcBuilders.standaloneSetup(new StatisticsController(mock(StatisticsService.class), manager))
                .setControllerAdvice(new CatalogueExceptionController(new StaticListableBeanFactory().getBeanProvider(Tracer.class)))
                .build();
    }

    @AfterEach
    void tearDown() {
        userspace.stop(0);
    }

    @Test
    void userspaceFailureIsABadGatewayWithoutInternalDetails() throws Exception {
        mockMvc.perform(get("/stats/service/usage/a/b"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value("Usage statistics are temporarily unavailable"))
                .andExpect(content().string(not(containsString("127.0.0.1"))))
                .andExpect(content().string(not(containsString("secret"))));
    }

    @Test
    void invalidDateIsABadRequestThatNamesTheParameter() throws Exception {
        mockMvc.perform(get("/stats/service/usage/a/b?start_date=2026-13-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'start_date'"));
    }

    @Test
    void startDateInTheFutureIsABadRequest() throws Exception {
        mockMvc.perform(get("/stats/service/usage/a/b?start_date=2999-01-01"))
                .andExpect(status().isBadRequest());
    }
}
