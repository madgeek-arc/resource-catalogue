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

package gr.uoa.di.madgik.resourcecatalogue.utils;

import java.util.Set;

/**
 * The resource types an Organisation onboards, each with its own configurable onboarding policy.
 */
public final class OnboardingResourceTypes {

    public static final Set<String> ALL = Set.of(
            "service", "datasource", "training_resource", "deployable_application", "adapter",
            "interoperability_record");

    private OnboardingResourceTypes() {
    }
}
