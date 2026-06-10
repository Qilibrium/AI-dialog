package com.example.aichat.service;

import com.example.aichat.domain.AgentProfile;
import com.example.aichat.domain.ConversationState;
import com.example.aichat.domain.SavedConversation;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

@Service
public class SummarizationService {

    private final AgentService agentService;
    private final ConversationManager manager;

    public SummarizationService(AgentService agentService, ConversationManager manager) {
        this.agentService = agentService;
        this.manager = manager;
    }

    /**
     * Один случайный агент суммирует диалог в SavedConversation.
     */
    public SavedConversation summarize(ConversationState state) {
        List<AgentProfile> agents = manager.getAgents();
        AgentProfile summarizer = agents.get(new Random().nextInt(agents.size()));

        // Склеиваем весь диалог в строку
        String transcript = state.getHistory().stream()
                .map(m -> m.speakerName() + ": " + m.text())
                .collect(Collectors.joining("\n"));

        // Просим модель вернуть строго заданный формат с маркерами - его проще распарсить,
        // чем свободный текст.
        String prompt = """
                Ниже разговор нескольких агентов на тему: "%s".

                %s

                Ты выступаешь в роли %s. Подведи итог разговора в строгом формате:

                ---SUMMARY---
                (одно-два предложения с общим выводом разговора)
                ---KEY_POINTS---
                - (первый ключевой тезис)
                - (второй ключевой тезис)
                - (третий ключевой тезис, если есть)
                ---END---

                Пиши по-русски. Никакого текста вне маркеров.
                """.formatted(state.getTopic(), transcript, summarizer.name());

        String raw = agentService.getChatClient().prompt()
                .system(summarizer.systemPrompt())
                .user(prompt)
                .call()
                .content();

        String summary = extractBetween(raw, "---SUMMARY---", "---KEY_POINTS---").trim();
        String keyPointsBlock = extractBetween(raw, "---KEY_POINTS---", "---END---").trim();

        // Разбиваем блок тезисов на строки, отрезаем "- " в начале
        List<String> keyPoints = Arrays.stream(keyPointsBlock.split("\n"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.startsWith("-") ? s.substring(1).trim() : s)
                .toList();

        return new SavedConversation(
                state.getId(),
                state.getTopic(),
                summary,
                keyPoints,
                Instant.now()
        );
    }

    // Утилита: достаёт текст между двумя маркерами.
    private String extractBetween(String text, String start, String end) {
        int s = text.indexOf(start);
        int e = text.indexOf(end);
        if (s == -1 || e == -1 || e <= s) return "";
        return text.substring(s + start.length(), e);
    }
}
