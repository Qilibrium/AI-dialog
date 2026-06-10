package com.example.aichat.service;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

@Service
public class ApiKeyStore {

    public record SlotInfo(String provider, String model, String displayName, ChatClient chatClient) {}

    public record SlotAndClient(int slot, ChatClient chatClient) {}

    public record TokenUsage(long promptTokens, long completionTokens) {
        public long total() { return promptTokens + completionTokens; }
    }

    private static final class TokenCounter {
        final LongAdder prompt = new LongAdder();
        final LongAdder completion = new LongAdder();
    }

    private final ConcurrentHashMap<Integer, SlotInfo> slots = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, TokenCounter> counters = new ConcurrentHashMap<>();

    public void store(int slot, SlotInfo info) {
        slots.put(slot, info);
        counters.put(slot, new TokenCounter());
    }

    public void clear(int slot) {
        slots.remove(slot);
        counters.remove(slot);
    }

    public SlotInfo get(int slot) {
        return slots.get(slot);
    }

    public boolean isLoaded(int slot) {
        return slots.containsKey(slot);
    }

    public int loadedCount() {
        return slots.size();
    }

    public void recordUsage(int slot, long promptTokens, long completionTokens) {
        TokenCounter c = counters.get(slot);
        if (c != null) {
            c.prompt.add(promptTokens);
            c.completion.add(completionTokens);
        }
    }

    public TokenUsage getTokenUsage(int slot) {
        TokenCounter c = counters.get(slot);
        if (c == null) return new TokenUsage(0, 0);
        return new TokenUsage(c.prompt.sum(), c.completion.sum());
    }

    public List<ChatClient> getLoadedClients() {
        return slots.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getValue().chatClient())
                .toList();
    }

    public List<SlotAndClient> getLoadedClientsWithSlots() {
        return slots.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new SlotAndClient(e.getKey(), e.getValue().chatClient()))
                .toList();
    }

    public ChatClient getAnyClient() {
        return slots.values().stream()
                .findFirst()
                .map(SlotInfo::chatClient)
                .orElse(null);
    }

    public Map<Integer, SlotInfo> all() {
        return Collections.unmodifiableMap(slots);
    }
}
