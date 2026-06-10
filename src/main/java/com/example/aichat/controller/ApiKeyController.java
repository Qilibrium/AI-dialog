package com.example.aichat.controller;

import com.example.aichat.service.ApiKeyStore;
import com.example.aichat.service.ApiKeyStore.SlotInfo;
import com.example.aichat.service.ProviderClientFactory;
import com.example.aichat.service.ProviderClientFactory.ValidationResult;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/key")
public class ApiKeyController {

    private final ApiKeyStore keyStore;
    private final ProviderClientFactory factory;

    public ApiKeyController(ApiKeyStore keyStore, ProviderClientFactory factory) {
        this.keyStore = keyStore;
        this.factory = factory;
    }

    public record LoadRequest(int slot, String apiKey, String provider) {}

    public record LoadResponse(boolean success, String displayName, String provider,
                               String model, String detectedAs, String error) {}

    @PostMapping("/load")
    public LoadResponse load(@RequestBody LoadRequest req) {
        if (req.slot() < 1 || req.slot() > 3) {
            return new LoadResponse(false, null, null, null, null, "Slot must be 1-3");
        }

        ValidationResult result = factory.createAndValidate(req.apiKey(), req.provider());

        if (result.success()) {
            keyStore.store(req.slot(), new SlotInfo(
                    result.provider(), result.model(), result.displayName(), result.chatClient()
            ));
            return new LoadResponse(true, result.displayName(), result.provider(), result.model(), null, null);
        } else {
            keyStore.clear(req.slot());
            String detected = detectLabel(req.apiKey());
            return new LoadResponse(false, null, null, null, detected, result.error());
        }
    }

    private String detectLabel(String key) {
        if (key == null || key.isBlank()) return "неизвестно";
        String k = key.trim();
        if (k.startsWith("sk-ant-")) return "Anthropic";
        if (k.startsWith("AIza"))   return "Google Gemini";
        if (k.startsWith("sk-"))    return "OpenAI";
        return "неизвестно";
    }

    @GetMapping("/usage")
    public Map<String, Object> usage() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 1; i <= 3; i++) {
            SlotInfo info = keyStore.get(i);
            if (info != null) {
                ApiKeyStore.TokenUsage usage = keyStore.getTokenUsage(i);
                result.put(String.valueOf(i), Map.of(
                        "displayName", info.displayName(),
                        "provider", info.provider(),
                        "promptTokens", usage.promptTokens(),
                        "completionTokens", usage.completionTokens(),
                        "totalTokens", usage.total()
                ));
            }
        }
        return result;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> slotMap = new HashMap<>();
        for (int i = 1; i <= 3; i++) {
            SlotInfo info = keyStore.get(i);
            if (info != null) {
                slotMap.put(String.valueOf(i), Map.of(
                        "provider", info.provider(),
                        "model", info.model(),
                        "displayName", info.displayName()
                ));
            } else {
                slotMap.put(String.valueOf(i), null);
            }
        }
        return Map.of(
                "slots", slotMap,
                "loadedCount", keyStore.loadedCount(),
                "readyToStart", keyStore.loadedCount() >= 2
        );
    }
}
