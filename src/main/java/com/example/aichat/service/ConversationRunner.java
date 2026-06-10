package com.example.aichat.service;

import com.example.aichat.domain.AgentMessage;
import com.example.aichat.domain.AgentMessage.MessageType;
import com.example.aichat.domain.AgentProfile;
import com.example.aichat.domain.ConversationState;
import com.example.aichat.domain.ConversationStatus;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

// Runnable - стандартный интерфейс Java с одним методом run().
// Любой объект, реализующий Runnable, можно отдать в поток на исполнение.
public class ConversationRunner implements Runnable {

    private final ConversationState state;
    private final AgentService agentService;
    private final List<AgentProfile> agents;
    private final int maxTurns;

    public ConversationRunner(ConversationState state,
                              AgentService agentService,
                              List<AgentProfile> agents,
                              int maxTurns) {
        this.state = state;
        this.agentService = agentService;
        this.agents = agents;
        this.maxTurns = maxTurns;
    }

    @Override
    public void run() {
        state.setStatus(ConversationStatus.RUNNING);

        int turn = 0;
        try {
            // Основной цикл: пока не упёрлись в лимит и пока не остановили
            while (turn < maxTurns && state.getStatus() != ConversationStatus.STOPPED) {

                // Если кто-то поставил на паузу - блокируемся и ждём интервенцию
                if (state.getStatus() == ConversationStatus.WAITING_INTERVENTION) {
                    handleIntervention();
                    if (state.getStatus() == ConversationStatus.STOPPED) break;
                }

                // Выбираем спикера по кругу
                AgentProfile speaker = agents.get(turn % agents.size());

                // Зовём модель - блокирующий вызов на несколько секунд
                String text = agentService.generateReply(speaker, state.getHistory());

                // Сохраняем реплику в историю и шлём на фронт
                AgentMessage msg = new AgentMessage(speaker.name(), text, MessageType.AGENT);
                state.getHistory().add(msg);
                sendToClient(msg);

                turn++;
            }

            // Цикл закончился - либо по лимиту, либо по STOP
            if (state.getStatus() != ConversationStatus.STOPPED) {
                state.setStatus(ConversationStatus.STOPPED);
                sendToClient(systemMsg("Диалог завершён (достигнут лимит реплик)."));
            }
        } catch (InterruptedException e) {
            // Поток прервали - восстанавливаем флаг прерывания и выходим
            Thread.currentThread().interrupt();
            state.setStatus(ConversationStatus.STOPPED);
        } catch (Exception e) {
            sendToClient(systemMsg("Ошибка: " + e.getMessage()));
            state.setStatus(ConversationStatus.STOPPED);
        } finally {
            // emitter.complete() закрывает SSE-соединение со стороны сервера
            SseEmitter emitter = state.getEmitter();
            if (emitter != null) {
                emitter.complete();
            }
        }
    }

    /**
     * Обработка паузы: блокируемся на CompletableFuture, ждём текст от пользователя,
     * добавляем его в историю, прогоняем всех агентов с короткими "принято".
     */
    private void handleIntervention() throws Exception {
        // CompletableFuture - "ячейка для будущего значения".
        // Поток runner вызовет .get() и заблокируется.
        // Поток controller вызовет .complete(text) - разблокирует и передаст текст.
        CompletableFuture<String> future = new CompletableFuture<>();
        state.getPendingIntervention().set(future);

        sendToClient(systemMsg("Диалог на паузе. Введите ваше сообщение и нажмите Send."));

        // .get() блокирует поток, пока кто-то не вызовет .complete().
        // Если пользователь нажмёт Stop - controller сделает .complete("") и статус STOPPED.
        String userText = future.get();

        // Пауза закончилась - чистим ячейку
        state.getPendingIntervention().set(null);

        // Если во время паузы нажали Stop - выходим
        if (state.getStatus() == ConversationStatus.STOPPED) {
            return;
        }

        // Записываем вмешательство в историю
        AgentMessage userMsg = new AgentMessage("Пользователь", userText, MessageType.USER);
        state.getHistory().add(userMsg);
        sendToClient(userMsg);

        // Каждый агент кратко подтверждает, что услышал
        for (AgentProfile agent : agents) {
            String ack = agentService.acknowledgeIntervention(agent, state.getHistory(), userText);
            AgentMessage ackMsg = new AgentMessage(agent.name(), ack, MessageType.AGENT);
            state.getHistory().add(ackMsg);
            sendToClient(ackMsg);
        }

        // Возвращаемся в RUNNING - цикл продолжится с учётом новой реплики
        state.setStatus(ConversationStatus.RUNNING);
    }

    /**
     * Отправка сообщения через SseEmitter на фронт.
     * SseEmitter.send() сериализует объект в JSON и шлёт как событие SSE.
     */
    private void sendToClient(AgentMessage msg) {
        try {
            SseEmitter emitter = state.getEmitter();
            if (emitter != null) {
                emitter.send(SseEmitter.event()
                        .name("message")
                        .data(msg));
            }
        } catch (IOException e) {
            // Клиент отвалился - помечаем диалог как остановленный
            state.setStatus(ConversationStatus.STOPPED);
        }
    }

    private AgentMessage systemMsg(String text) {
        return new AgentMessage("Система", text, MessageType.SYSTEM);
    }
}
