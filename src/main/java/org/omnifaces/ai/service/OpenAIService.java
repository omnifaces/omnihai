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

import static org.omnifaces.ai.helper.JsonHelper.findFirstNonBlankByPaths;
import static org.omnifaces.ai.helper.JsonHelper.isEmpty;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import jakarta.json.Json;
import jakarta.json.JsonObject;

import org.omnifaces.ai.AIConfig;
import org.omnifaces.ai.AIModality;
import org.omnifaces.ai.AIModelVersion;
import org.omnifaces.ai.AIProvider;
import org.omnifaces.ai.AIService;
import org.omnifaces.ai.exception.AIException;
import org.omnifaces.ai.exception.AIResponseException;
import org.omnifaces.ai.mime.MimeType;
import org.omnifaces.ai.model.ChatInput.Attachment;
import org.omnifaces.ai.model.ModerationOptions;
import org.omnifaces.ai.model.ModerationOptions.Category;
import org.omnifaces.ai.model.ModerationResult;

/**
 * AI service implementation using OpenAI API.
 *
 * <h2>Required Configuration</h2>
 * <p>
 * The following configuration properties must be provided via {@link AIConfig}:
 * <ul>
 * <li>provider: {@link AIProvider#OPENAI}</li>
 * <li>apiKey: your OpenAI API key</li>
 * </ul>
 *
 * <h2>Optional Configuration</h2>
 * <p>
 * The following configuration properties are optional. See {@link AIProvider#OPENAI} for defaults.
 * <ul>
 * <li>model: the model to use</li>
 * <li>endpoint: the API endpoint URL</li>
 * </ul>
 *
 * @author Bauke Scholtz
 * @since 1.0
 * @see AIProvider#OPENAI
 * @see BaseAIService
 * @see AIService
 * @see <a href="https://platform.openai.com/docs/api-reference">API Reference</a>
 */
public class OpenAIService extends BaseAIService {

    private static final long serialVersionUID = 1L;

    private static final AIModelVersion GPT_4 = AIModelVersion.of("gpt", 4);
    private static final AIModelVersion GPT_5 = AIModelVersion.of("gpt", 5);
    private static final AIModelVersion GPT_5_1 = AIModelVersion.of("gpt", 5, 1);
    private static final AIModelVersion GPT_6_1 = AIModelVersion.of("gpt", 6, 1);
    private static final AIModelVersion DALL_E = AIModelVersion.of("dall-e");

    /**
     * Constructs an OpenAI service with the specified configuration.
     *
     * @param config the AI configuration
     * @see AIConfig
     */
    public OpenAIService(AIConfig config) {
        super(config);
    }

    @Override
    public boolean supportsModality(AIModality modality) {
        var currentModelVersion = getModelVersion();
        var fullModelName = getModelName().toLowerCase(Locale.ROOT);

        return switch (modality) {
            case IMAGE_ANALYSIS -> currentModelVersion.gte(GPT_4) || fullModelName.contains("vision");
            case IMAGE_GENERATION -> currentModelVersion.gte(DALL_E) || fullModelName.contains("image");
            case AUDIO_ANALYSIS -> currentModelVersion.gte(GPT_4) || fullModelName.contains("transcribe");
            case AUDIO_GENERATION -> fullModelName.contains("tts");
            case VIDEO_ANALYSIS, VIDEO_GENERATION -> false;
        };
    }

    /**
     * Returns whether this OpenAI based service supports native moderation for the given categories. When {@code true},
     * {@link #moderateContentAsync(String, ModerationOptions)} will use OpenAI's moderation API. When {@code false}, it falls back to the chat-based moderation
     * in {@link BaseAIService}.
     *
     * @implNote The default implementation checks if all categories are {@link Category#isOpenAISupported()}.
     * @param categories The moderation categories to check.
     * @return {@code true} if all categories are supported by OpenAI's moderation API.
     */
    public boolean supportsOpenAIModerationCapability(Set<String> categories) {
        return categories.stream().allMatch(Category.OPENAI_SUPPORTED_CATEGORY_NAMES::contains);
    }

    /**
     * Returns whether this OpenAI based service supports the OpenAI native transcription API. When {@code true}, {@link #transcribeAsync(byte[])} will use
     * OpenAI native transcription API. When {@code false}, it falls back to the chat-based transcription in {@link BaseAIService}.
     *
     * @implNote The default implementation returns true.
     * @return {@code true} if this service supports OpenAI's transcription API.
     */
    public boolean supportsOpenAITranscriptionCapability() {
        return true;
    }

    /**
     * Returns whether this OpenAI based service implementation supports the OpenAI {@code responses} API as replacement for the legacy {@code chat/completions}
     * API.
     *
     * @implNote The default implementation returns true if {@link #getModelVersion()} is at least {@code GPT-4}.
     * @return Whether this OpenAI based service implementation supports the OpenAI {@code responses} API as replacement for the legacy {@code chat/completions}
     * API.
     */
    public boolean supportsOpenAIResponsesApi() {
        return getModelVersion().gte(GPT_4);
    }

    /**
     * Returns whether this OpenAI based service implementation supports the OpenAI {@code files} API for file attachments.
     *
     * @implNote The default implementation delegates to {@link #supportsOpenAIResponsesApi()}.
     * @return Whether this OpenAI based service implementation supports the OpenAI {@code files} API for file attachments.
     */
    public boolean supportsOpenAIFilesApi() {
        return supportsOpenAIResponsesApi();
    }

    /**
     * Returns whether this OpenAI based service implementation supports {@code tool_choice=required}, forcing the model to invoke a tool rather than leaving
     * the choice to it. When {@code false}, the field is omitted and the model decides by itself whether to invoke a tool.
     *
     * @implNote The default implementation returns true.
     * @return Whether this OpenAI based service implementation supports {@code tool_choice=required}.
     * @since 1.7
     */
    public boolean supportsOpenAIToolChoiceRequired() {
        return true;
    }

    /**
     * Returns whether this OpenAI based service implementation honors the {@code user_location} of the web search tool. When {@code false}, the location is
     * appended to the system prompt instead.
     *
     * @implNote The default implementation returns true.
     * @return Whether this OpenAI based service implementation honors the {@code user_location} of the web search tool.
     * @since 1.7
     */
    public boolean supportsOpenAIWebSearchUserLocation() {
        return true;
    }

    /**
     * Returns whether this OpenAI based service implementation accepts {@code none} as reasoning effort, actively disabling reasoning. When {@code false}, a
     * request for {@link org.omnifaces.ai.model.ChatOptions.ReasoningEffort#NONE} falls back to the lowest effort the model does accept,
     * {@link org.omnifaces.ai.model.ChatOptions.ReasoningEffort#LOW}, and {@link org.omnifaces.ai.model.ChatOptions.ReasoningEffort#AUTO} falls back to
     * {@link org.omnifaces.ai.model.ChatOptions.ReasoningEffort#MEDIUM}.
     *
     * @implNote The default implementation returns true if {@link #getModelVersion()} is at least {@code GPT-5.1} and below {@code GPT-6.1}, and the model is
     * not an {@code astra} model.
     * @return Whether this OpenAI based service implementation accepts {@code none} as reasoning effort.
     * @since 1.7
     */
    public boolean supportsOpenAIReasoningEffortNone() {
        var currentModelVersion = getModelVersion();
        return currentModelVersion.gte(GPT_5_1) && currentModelVersion.lt(GPT_6_1) && !getModelName().toLowerCase(Locale.ROOT).contains("astra");
    }

    /**
     * Returns whether this OpenAI based service implementation sends {@link org.omnifaces.ai.model.ChatInput#getToolResults()} as {@code function_call} and
     * {@code function_call_output} items of the {@code responses} API, next to the message text which reports them too. When {@code false}, they reach the
     * model through the message text only.
     *
     * @implNote The default implementation delegates to {@link #supportsOpenAIResponsesApi()}.
     * @return Whether this OpenAI based service implementation sends tool results as {@code function_call_output} items.
     * @since 1.7.5
     */
    public boolean supportsOpenAIFunctionCallOutput() {
        return supportsOpenAIResponsesApi();
    }

    @Override
    public boolean supportsStreaming() {
        return supportsOpenAIResponsesApi();
    }

    @Override
    public boolean supportsFileAttachments() {
        return getModelVersion().gte(GPT_4);
    }

    @Override
    public boolean supportsFileAttachmentsInHistory() {
        return supportsOpenAIFilesApi();
    }

    @Override
    public boolean supportsStructuredOutput() {
        return getModelVersion().gte(GPT_4);
    }

    @Override
    public boolean supportsWebSearch() {
        return supportsOpenAIResponsesApi();
    }

    @Override
    public boolean supportsReasoningEffort() {
        return getModelVersion().gte(GPT_5);
    }

    /**
     * Returns only authorization bearer header with API key as value.
     */
    @Override
    protected Map<String, String> getRequestHeaders() {
        return Map.of("Authorization", "Bearer ".concat(apiKey));
    }

    /**
     * If {@link #supportsOpenAIResponsesApi()} then returns {@code responses} else {@code chat/completions}.
     */
    @Override
    protected String getChatPath(boolean streaming) {
        return supportsOpenAIResponsesApi() ? "responses" : "chat/completions";
    }

    /**
     * Returns {@code files}.
     */
    @Override
    protected String getFilesPath() {
        return "files";
    }

    @Override
    protected UploadedFileJsonStructure getUploadedFileJsonStructure() {
        return new UploadedFileJsonStructure("data", "filename", "id", "created_at");
    }

    /**
     * Returns {@code image/generations}.
     */
    @Override
    protected String getGenerateImagePath() {
        return "images/generations";
    }

    @Override
    public CompletableFuture<ModerationResult> moderateContentAsync(String content, ModerationOptions options) throws AIException {
        if (supportsOpenAIModerationCapability(options.getCategories())) {
            var payload = Json.createObjectBuilder().add("input", content).build();
            return HTTP_CLIENT.post(this, "moderations", payload).thenApply(response -> parseOpenAIModerationResult(response, options));
        }
        else {
            return super.moderateContentAsync(content, options);
        }
    }

    /**
     * Parses the moderation result from OpenAI's moderation API response.
     *
     * @param responseJson The JSON response from OpenAI's moderation API.
     * @param options The moderation options containing categories and threshold.
     * @return The parsed moderation result.
     * @throws AIResponseException If the response cannot be parsed as JSON or is missing moderation results.
     */
    protected ModerationResult parseOpenAIModerationResult(JsonObject responseJson, ModerationOptions options) throws AIResponseException {
        var results = responseJson.getJsonArray("results");

        if (isEmpty(results)) {
            throw new AIResponseException("Response is empty", responseJson);
        }

        var result = results.getJsonObject(0);
        var scores = new HashMap<String, Double>();
        var flagged = false;

        if (result.containsKey("category_scores")) {
            var categoryScores = result.getJsonObject("category_scores");

            for (var category : categoryScores.keySet()) {
                if (options.getCategories().contains(category.split("/", 2)[0])) {
                    var score = categoryScores.getJsonNumber(category).doubleValue();
                    scores.put(category, score);

                    if (score > options.getThreshold()) {
                        flagged = true;
                    }
                }
            }
        }

        return new ModerationResult(flagged, scores);
    }

    @Override
    public CompletableFuture<String> transcribeAsync(byte[] audio) throws AIException {
        if (supportsOpenAITranscriptionCapability()) {
            var mimeType = MimeType.guessMimeType(audio);
            return transcribeOpenAIAsync(new Attachment(audio, mimeType, "audio." + mimeType.extension()));
        }
        else {
            return super.transcribeAsync(audio);
        }
    }

    @Override
    public CompletableFuture<String> transcribeAsync(Path audio) throws AIException {
        if (supportsOpenAITranscriptionCapability()) {
            return transcribeOpenAIAsync(new Attachment(audio));
        }
        else {
            return super.transcribeAsync(audio);
        }
    }

    private CompletableFuture<String> transcribeOpenAIAsync(Attachment attachment) {
        return HTTP_CLIENT.upload(this, "audio/transcriptions", attachment.withMetadata(Map.of("model", getModelName(), "response_format", "json")))
            .thenApply(this::parseOpenAITranscribeResponse);
    }

    /**
     * Parses the transcription result from OpenAI's transcription API response.
     *
     * @param responseJson The JSON response from OpenAI's transcription API.
     * @return The transcription result.
     * @throws AIResponseException If the response cannot be parsed as JSON or is missing transcription text.
     * @since 1.1
     */
    protected String parseOpenAITranscribeResponse(JsonObject responseJson) throws AIResponseException {
        return findFirstNonBlankByPaths(responseJson, List.of("text")).orElseThrow(() -> new AIResponseException("No transcription text found", responseJson));
    }

    /**
     * Returns {@code audio/speech}.
     */
    @Override
    protected String getGenerateAudioPath() {
        return "audio/speech";
    }

}
