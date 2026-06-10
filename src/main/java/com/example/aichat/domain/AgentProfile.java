package com.example.aichat.domain;

// Описание агента: имя для отображения + system prompt, задающий его характер.
public record AgentProfile(String name, String systemPrompt) {}
