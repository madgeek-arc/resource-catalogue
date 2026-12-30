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

package gr.uoa.di.madgik.resourcecatalogue.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Connection details of the EOSC Userspace statistics API.
 * The feature is considered enabled only when both url and token are set.
 */
@Configuration
@ConfigurationProperties(prefix = "userspace-statistics")
public class UserspaceStatisticsProperties {

    private String url;
    private String token;

    /** The time to wait for a connection. */
    private Duration connectTimeout = Duration.ofSeconds(2);
    /** The time to wait for data on an open connection. */
    private Duration responseTimeout = Duration.ofSeconds(10);
    /** The time one call can take, including reading its response. */
    private Duration callTimeout = Duration.ofSeconds(15);
    /** The time all the calls of one request can take together. */
    private Duration totalTimeout = Duration.ofSeconds(30);

    public boolean isEnabled() {
        return StringUtils.hasText(url) && StringUtils.hasText(token);
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getResponseTimeout() {
        return responseTimeout;
    }

    public void setResponseTimeout(Duration responseTimeout) {
        this.responseTimeout = responseTimeout;
    }

    public Duration getCallTimeout() {
        return callTimeout;
    }

    public void setCallTimeout(Duration callTimeout) {
        this.callTimeout = callTimeout;
    }

    public Duration getTotalTimeout() {
        return totalTimeout;
    }

    public void setTotalTimeout(Duration totalTimeout) {
        this.totalTimeout = totalTimeout;
    }
}
