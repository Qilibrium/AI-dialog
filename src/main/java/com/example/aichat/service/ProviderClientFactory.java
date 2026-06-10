package com.example.aichat.service;

import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Component
public class ProviderClientFactory {

    public record ValidationResult(
            boolean success,
            String provider,
            String model,
            String displayName,
            ChatClient chatClient,
            String error
    ) {}

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /**
     * @param rawKey   API ключ
     * @param provider явный провайдер ("openai","anthropic","gemini","groq") или null/""  → авто-детект
     */
    public ValidationResult createAndValidate(String rawKey, String provider) {
        String apiKey = rawKey == null ? "" : rawKey.trim();
        if (apiKey.isBlank()) {
            return fail("API ключ не может быть пустым");
        }
        String type = (provider != null && !provider.isBlank()) ? provider : detectType(apiKey);
        try {
            return switch (type) {
                case "anthropic" -> buildAnthropic(apiKey);
                case "gemini"    -> buildGemini(apiKey);
                case "groq"      -> buildGroq(apiKey);
                case "deepseek"  -> buildDeepSeek(apiKey);
                case "lmstudio"  -> buildLmStudio(apiKey); // apiKey = base URL
                default          -> buildOpenAi(apiKey);
            };
        } catch (Exception e) {
            return fail(friendlyError(e));
        }
    }

    private String detectType(String key) {
        if (key.startsWith("sk-ant-")) return "anthropic";
        if (key.startsWith("AIza"))   return "gemini";
        if (key.startsWith("gsk_"))   return "groq";
        return "openai";
    }

    // ---- Builders: validate via /models (free, no tokens) then create ChatClient ----

    private ValidationResult buildOpenAi(String apiKey) throws Exception {
        validateViaModels(
                "https://api.openai.com/v1/models",
                HttpRequest.newBuilder().header("Authorization", "Bearer " + apiKey));

        var api = OpenAiApi.builder()
                .baseUrl("https://api.openai.com")
                .apiKey(apiKey)
                .build();
        var model = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gpt-4o-mini").temperature(0.8).build())
                .build();
        return new ValidationResult(true, "openai", "gpt-4o-mini",
                "OpenAI GPT-4o mini", ChatClient.create(model), null);
    }

    private ValidationResult buildAnthropic(String apiKey) throws Exception {
        validateViaModels(
                "https://api.anthropic.com/v1/models",
                HttpRequest.newBuilder()
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", "2023-06-01"));

        var api = AnthropicApi.builder().apiKey(apiKey).build();
        var model = AnthropicChatModel.builder()
                .anthropicApi(api)
                .defaultOptions(AnthropicChatOptions.builder()
                        .model("claude-haiku-4-5-20251001").temperature(0.8).maxTokens(1024).build())
                .build();
        return new ValidationResult(true, "anthropic", "claude-haiku-4-5-20251001",
                "Anthropic Claude Haiku", ChatClient.create(model), null);
    }

    private ValidationResult buildGroq(String apiKey) throws Exception {
        validateViaModels(
                "https://api.groq.com/openai/v1/models",
                HttpRequest.newBuilder().header("Authorization", "Bearer " + apiKey));

        var api = OpenAiApi.builder()
                .baseUrl("https://api.groq.com/openai")
                .apiKey(apiKey)
                .build();
        var model = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("llama-3.1-8b-instant").temperature(0.8).build())
                .build();
        return new ValidationResult(true, "groq", "llama-3.1-8b-instant",
                "Groq Llama 3.1", ChatClient.create(model), null);
    }

    private ValidationResult buildLmStudio(String baseUrl) throws Exception {
        String url = baseUrl.isBlank() ? "http://localhost:1234" : baseUrl.replaceAll("/+$", "");

        // GET /v1/models — проверяем доступность и узнаём имя загруженной модели
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url + "/v1/models"))
                .GET()
                .timeout(Duration.ofSeconds(8))
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new RuntimeException("LM Studio недоступна: HTTP " + resp.statusCode());
        }

        // Парсим первую модель из списка
        String modelId = extractFirstModelId(resp.body());
        if (modelId == null) modelId = "local-model";

        var api = OpenAiApi.builder()
                .baseUrl(url)
                .apiKey("lm-studio") // LM Studio не проверяет ключ
                .build();
        var model = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(modelId).temperature(0.8).build())
                .build();
        return new ValidationResult(true, "lmstudio", modelId,
                "LM Studio: " + modelId, ChatClient.create(model), null);
    }

    // Извлекает id первой модели из JSON: {"data":[{"id":"..."},...]}
    private String extractFirstModelId(String json) {
        int idx = json.indexOf("\"id\":\"");
        if (idx == -1) return null;
        int start = idx + 6;
        int end   = json.indexOf('"', start);
        return end == -1 ? null : json.substring(start, end);
    }

    private ValidationResult buildDeepSeek(String apiKey) throws Exception {
        validateViaModels(
                "https://api.deepseek.com/models",
                HttpRequest.newBuilder().header("Authorization", "Bearer " + apiKey));

        var api = OpenAiApi.builder()
                .baseUrl("https://api.deepseek.com")
                .apiKey(apiKey)
                .build();
        var model = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("deepseek-chat").temperature(0.8).build())
                .build();
        return new ValidationResult(true, "deepseek", "deepseek-chat",
                "DeepSeek Chat", ChatClient.create(model), null);
    }

    private ValidationResult buildGemini(String apiKey) throws Exception {
        // Gemini list-models endpoint accepts key as query param
        validateViaModels(
                "https://generativelanguage.googleapis.com/v1beta/models?key=" + apiKey,
                HttpRequest.newBuilder());

        var api = OpenAiApi.builder()
                .baseUrl("https://generativelanguage.googleapis.com/v1beta/openai/")
                .apiKey(apiKey)
                .build();
        var model = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model("gemini-2.5-flash").temperature(0.8).build())
                .build();
        return new ValidationResult(true, "gemini", "gemini-2.5-flash",
                "Google Gemini 2.5 Flash", ChatClient.create(model), null);
    }

    /**
     * Делает GET-запрос к endpoint списка моделей.
     * Не тратит токены. Бросает исключение с текстом ошибки при статусе != 200.
     */
    private void validateViaModels(String url, HttpRequest.Builder reqBuilder) throws Exception {
        HttpRequest request = reqBuilder
                .uri(URI.create(url))
                .GET()
                .timeout(Duration.ofSeconds(15))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() == 200) return;

        // Пробуем извлечь сообщение об ошибке из JSON
        String body = response.body();
        String msg  = extractJsonMessage(body);
        String status = response.statusCode() + "";

        if (msg != null) {
            throw new RuntimeException(status + " - " + body); // friendlyError распарсит
        }
        throw new RuntimeException("HTTP " + status + ": " + body.substring(0, Math.min(body.length(), 200)));
    }

    // ---- Error helpers ----

    private ValidationResult fail(String error) {
        return new ValidationResult(false, null, null, null, null, error);
    }

    private String friendlyError(Exception e) {
        String msg = e.getMessage();
        if (msg == null) return "Неизвестная ошибка";

        String apiMsg = extractJsonMessage(msg);
        if (apiMsg != null) {
            if (msg.contains("401")) return "Неверный ключ: " + apiMsg;
            if (msg.contains("403")) return "Доступ запрещён: " + apiMsg;
            if (msg.contains("429")) return "Превышен лимит (429): " + apiMsg;
            return apiMsg;
        }

        if (msg.contains("401")) return "Неверный API ключ";
        if (msg.contains("402")) return "Недостаточно средств на счету провайдера";
        if (msg.contains("403")) return "Доступ запрещён";
        if (msg.contains("429")) return "Превышен лимит запросов — попробуйте позже";
        if (msg.contains("refused") || msg.contains("connect")) return "Сервер недоступен";
        return msg.length() > 200 ? msg.substring(0, 200) + "…" : msg;
    }

    private String extractJsonMessage(String raw) {
        if (raw == null) return null;
        int idx = raw.indexOf("\"message\":\"");
        if (idx == -1) return null;
        int start = idx + 11;
        int end   = raw.indexOf('"', start);
        if (end == -1) return null;
        String s = raw.substring(start, end);
        return s.isBlank() ? null : s;
    }
}
