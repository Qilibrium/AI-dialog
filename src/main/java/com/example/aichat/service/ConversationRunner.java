package com.example.aichat.service;

import com.example.aichat.domain.AgentMessage;
import com.example.aichat.domain.AgentMessage.MessageType;
import com.example.aichat.domain.AgentProfile;
import com.example.aichat.domain.ConversationState;
import com.example.aichat.domain.ConversationStatus;
import com.example.aichat.service.ApiKeyStore.SlotAndClient;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class ConversationRunner implements Runnable {

    private final ConversationState state;
    private final AgentService agentService;
    private final ApiKeyStore keyStore;
    private final List<AgentProfile> agents;
    private final List<SlotAndClient> slotClients;
    private final int maxTurns;

    public ConversationRunner(ConversationState state,
                              AgentService agentService,
                              ApiKeyStore keyStore,
                              List<AgentProfile> agents,
                              List<SlotAndClient> slotClients,
                              int maxTurns) {
        this.state = state;
        this.agentService = agentService;
        this.keyStore = keyStore;
        this.agents = agents;
        this.slotClients = slotClients;
        this.maxTurns = maxTurns;
    }

    @Override
    public void run() {
        state.setStatus(ConversationStatus.RUNNING);
        String topic = state.getTopic();

        // Добавляем тему в историю как первое сообщение — агенты видят её в контексте
        AgentMessage topicMsg = new AgentMessage("Система",
                "Тема обсуждения: " + topic, MessageType.SYSTEM);
        state.getHistory().add(topicMsg);
        sendToClient(topicMsg);

        int turn = 0;
        try {
            while (turn < maxTurns && state.getStatus() != ConversationStatus.STOPPED) {

                if (state.getStatus() == ConversationStatus.WAITING_INTERVENTION) {
                    handleIntervention(turn);
                    if (state.getStatus() == ConversationStatus.STOPPED) break;
                }

                AgentProfile speaker = agents.get(turn % agents.size());
                SlotAndClient sc = slotClients.get(turn % slotClients.size());

                AgentService.GenerateResult result = agentService.generateReply(
                        speaker, state.getHistory(), topic, sc.chatClient());
                keyStore.recordUsage(sc.slot(), result.promptTokens(), result.completionTokens());

                AgentMessage msg = new AgentMessage(speaker.name(), result.content(), MessageType.AGENT);
                state.getHistory().add(msg);
                sendToClient(msg);

                turn++;
            }

            if (state.getStatus() != ConversationStatus.STOPPED) {
                state.setStatus(ConversationStatus.STOPPED);
                sendToClient(systemMsg("Диалог завершён (достигнут лимит реплик)."));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            state.setStatus(ConversationStatus.STOPPED);
        } catch (Exception e) {
            sendToClient(systemMsg("⚠ " + friendlyRunError(e)));
            state.setStatus(ConversationStatus.STOPPED);
        } finally {
            SseEmitter emitter = state.getEmitter();
            if (emitter != null) {
                emitter.complete();
            }
        }
    }

    private void handleIntervention(int turn) throws Exception {
        CompletableFuture<String> future = new CompletableFuture<>();
        state.getPendingIntervention().set(future);

        sendToClient(systemMsg("Диалог на паузе. Введите ваше сообщение и нажмите Send."));

        String userText = future.get();
        state.getPendingIntervention().set(null);

        if (state.getStatus() == ConversationStatus.STOPPED) {
            return;
        }

        AgentMessage userMsg = new AgentMessage("Пользователь", userText, MessageType.USER);
        state.getHistory().add(userMsg);
        sendToClient(userMsg);

        for (int i = 0; i < agents.size(); i++) {
            AgentProfile agent = agents.get(i);
            SlotAndClient sc = slotClients.get(i % slotClients.size());
            AgentService.GenerateResult result = agentService.acknowledgeIntervention(
                    agent, state.getHistory(), userText, sc.chatClient());
            keyStore.recordUsage(sc.slot(), result.promptTokens(), result.completionTokens());
            AgentMessage ackMsg = new AgentMessage(agent.name(), result.content(), MessageType.AGENT);
            state.getHistory().add(ackMsg);
            sendToClient(ackMsg);
        }

        state.setStatus(ConversationStatus.RUNNING);
    }

    private void sendToClient(AgentMessage msg) {
        try {
            SseEmitter emitter = state.getEmitter();
            if (emitter != null) {
                emitter.send(SseEmitter.event().name("message").data(msg));
            }
        } catch (IOException e) {
            state.setStatus(ConversationStatus.STOPPED);
        }
    }

    private AgentMessage systemMsg(String text) {
        return new AgentMessage("Система", text, MessageType.SYSTEM);
    }

    private String friendlyRunError(Exception e) {
        String msg = e.getMessage();
        if (msg == null) return "Неизвестная ошибка";

        // Извлекаем "message" из JSON тела ответа API
        String apiMsg = extractJsonField(msg, "message");

        if (msg.contains("402")) {
            String detail = apiMsg != null ? apiMsg : "Insufficient Balance";
            return "Недостаточно средств на счету провайдера (" + detail + "). Пополните баланс и перезапустите диалог.";
        }
        if (msg.contains("429")) return "Превышен лимит запросов (429). Подождите немного и попробуйте снова.";
        if (msg.contains("401")) return "Недействительный API ключ (401). Загрузите ключ заново на главной странице.";
        if (msg.contains("403")) return "Доступ запрещён (403). Проверьте права доступа ключа.";
        if (msg.contains("503") || msg.contains("502")) return "Сервис провайдера временно недоступен. Попробуйте позже.";

        if (apiMsg != null) return apiMsg;
        return msg.length() > 200 ? msg.substring(0, 200) + "…" : msg;
    }

    private String extractJsonField(String raw, String field) {
        String search = "\"" + field + "\":\"";
        int idx = raw.indexOf(search);
        if (idx == -1) return null;
        int start = idx + search.length();
        int end = raw.indexOf('"', start);
        if (end == -1) return null;
        String s = raw.substring(start, end);
        return s.isBlank() ? null : s;
    }
}
