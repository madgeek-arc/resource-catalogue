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

package gr.uoa.di.madgik.resourcecatalogue.service;

import java.util.Map;

/**
 * Statistics (offers, opinions, project items, views, downloads) from the EOSC Userspace API.
 * All methods return an empty map when the feature is not configured or Userspace cannot be reached.
 */
public interface UserspaceStatisticsService {

    /**
     * Get the statistics of a Service.
     *
     * @param id the Service id
     * @return the statistics as returned by Userspace
     */
    Map<String, Object> getServiceStatistics(String id);

    /**
     * Get the statistics of all the Services of a Provider.
     *
     * @param providerId the Provider id
     * @return a map with the keys {@code totals} (counts summed over the Services) and
     *         {@code services} (a list with the id, name and counts of each Service)
     */
    Map<String, Object> getProviderStatistics(String providerId);
}
