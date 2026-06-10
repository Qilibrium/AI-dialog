package com.example.aichat.domain;

import java.time.Instant;
import java.util.List;

// DTO для сохранения в JSON-файл. Это "сжатый снимок" диалога:
// тема, ключевые тезисы, время сохранения.
public record SavedConversation(
        String id,
        String topic,
        String summary,           // краткое резюме, написанное одним из агентов
        List<String> keyPoints,   // выжимка тезисов
        Instant savedAt
) {}
