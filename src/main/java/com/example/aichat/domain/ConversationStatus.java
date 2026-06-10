package com.example.aichat.domain;

// Все возможные состояния диалога. Enum в Java - это полноценный класс
// с фиксированным набором экземпляров. Удобно для state machine.
public enum ConversationStatus {
    STARTING,                // создан, цикл ещё не запустился
    RUNNING,                 // агенты говорят
    WAITING_INTERVENTION,    // на паузе, ждём текст от пользователя
    STOPPED                  // остановлен, ждёт Save/Delete
}
