/*
 * Copyright OmniFaces
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */
package org.omnifaces.ai.service;

import java.util.Locale;
import java.util.Set;

import org.omnifaces.ai.AIConfig;
import org.omnifaces.ai.AIModality;
import org.omnifaces.ai.AIModelVersion;
import org.omnifaces.ai.AIProvider;
import org.omnifaces.ai.AIService;

/**
 * AI service implementation using xAI API.
 *
 * <h2>Required Configuration</h2>
 * <p>
 * The following configuration properties must be provided via {@link AIConfig}:
 * <ul>
 * <li>provider: {@link AIProvider#XAI}</li>
 * <li>apiKey: your xAI API key</li>
 * </ul>
 *
 * <h2>Optional Configuration</h2>
 * <p>
 * The following configuration properties are optional. See {@link AIProvider#XAI} for defaults.
 * <ul>
 * <li>model: the model to use</li>
 * <li>endpoint: the API endpoint URL</li>
 * </ul>
 *
 * @author Bauke Scholtz
 * @since 1.0
 * @see AIProvider#XAI
 * @see OpenAIService
 * @see BaseAIService
 * @see AIService
 * @see <a href="https://docs.x.ai/docs/api-reference">API Reference</a>
 */
public class XAIService extends OpenAIService {

    private static final long serialVersionUID = 1L;

    private static final AIModelVersion GROK_4 = AIModelVersion.of("grok", 4);
    private static final AIModelVersion GROK_4_20 = AIModelVersion.of("grok", 4, 20);

    /**
     * Constructs an xAI service with the specified configuration.
     *
     * @param config the AI configuration
     * @see AIConfig
     */
    public XAIService(AIConfig config) {
        super(config);
    }

    @Override
    public boolean supportsModality(AIModality modality) {
        var currentModelVersion = getModelVersion();
        var fullModelName = getModelName().toLowerCase(Locale.ROOT);

        return switch (modality) {
            case IMAGE_ANALYSIS -> currentModelVersion.gte(GROK_4) || fullModelName.contains("vision");
            case IMAGE_GENERATION -> fullModelName.contains("image");
            case VIDEO_GENERATION -> fullModelName.contains("video");
            default -> false;
        };
    }

    @Override
    public boolean supportsFileAttachments() {
        return true; // Not version-bound, support is API-bound.
    }

    @Override
    public boolean supportsStructuredOutput() {
        return true; // Not version-bound, support is API-bound.
    }

    @Override
    public boolean supportsReasoningEffort() {
        return getModelVersion().gte(GROK_4_20) && getModelName().toLowerCase(Locale.ROOT).contains("multi-agent");
    }

    @Override
    public boolean supportsOpenAIResponsesApi() {
        return getModelVersion().gte(GROK_4);
    }

    @Override
    public boolean supportsOpenAIFilesApi() {
        return true; // Not version-bound, support is API-bound.
    }

    @Override
    public boolean supportsOpenAIModerationCapability(Set<String> categories) {
        return false;
    }

    @Override
    public boolean supportsOpenAITranscriptionCapability() {
        return false;
    }

    @Override
    public boolean supportsOpenAIFunctionCallOutput() {
        return false;
    }

    /**
     * Returns {@code videos/generations}.
     */
    @Override
    protected String getGenerateVideoPath() {
        return "videos/generations";
    }

    /**
     * Returns {@code videos/{jobId}}, as xAI polls the job outside the endpoint it was submitted to.
     */
    @Override
    protected String getVideoGenerationPath(String jobId) {
        return "videos/" + jobId;
    }

}
