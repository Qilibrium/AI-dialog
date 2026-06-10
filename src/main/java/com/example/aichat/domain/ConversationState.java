package com.example.aichat.domain;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

// Состояние одного активного диалога. Этот объект шарится между потоками:
// читает/пишет web-поток (controller) и runner-поток (цикл диалога).
// Поэтому все мутабельные поля должны быть потокобезопасными.
public class ConversationState {

    private final String id;       // UUID диалога, по нему ищем state в Manager
    private final String topic;    // тема, не меняется после создания

    // CopyOnWriteArrayList - потокобезопасный List.
    // Запись копирует весь массив (медленно), но чтение - без блокировок (быстро).
    // Для истории диалога подходит: пишем редко, читаем часто.
    private final List<AgentMessage> history = new CopyOnWriteArrayList<>();

    // volatile: гарантирует, что изменение статуса из runner-потока
    // сразу видит web-поток и наоборот. Без volatile JVM может закешировать
    // значение в регистре, и другой поток "не увидит" изменение.
    private volatile ConversationStatus status = ConversationStatus.STARTING;

    // AtomicReference - "ячейка" с потокобезопасной заменой значения.
    // Хранит CompletableFuture, который runner ждёт во время паузы.
    // При обычном RUNNING здесь null.
    private final AtomicReference<CompletableFuture<String>> pendingIntervention =
            new AtomicReference<>();

    // SseEmitter - объект Spring, через который сервер шлёт события клиенту.
    // Тоже volatile, потому что эмиттер устанавливается из web-потока,
    // а используется из runner-потока.
    private volatile SseEmitter emitter;

    public ConversationState(String id, String topic) {
        this.id = id;
        this.topic = topic;
    }

    public String getId() { return id; }
    public String getTopic() { return topic; }
    public List<AgentMessage> getHistory() { return history; }
    public ConversationStatus getStatus() { return status; }
    public void setStatus(ConversationStatus status) { this.status = status; }
    public SseEmitter getEmitter() { return emitter; }
    public void setEmitter(SseEmitter emitter) { this.emitter = emitter; }
    public AtomicReference<CompletableFuture<String>> getPendingIntervention() {
        return pendingIntervention;
    }
}
