package com.example.aichat.domain;

// Реплика в диалоге. type нужен, чтобы на фронте по-разному
// отображать реплики агентов, пользователя и системные сообщения.
public record AgentMessage(String speakerName, String text, MessageType type) {

    public enum MessageType {
        AGENT,    // обычная реплика агента
        USER,     // вмешательство пользователя
        SYSTEM    // служебные: "пауза", "остановлено", "сохранено"
    }
}
