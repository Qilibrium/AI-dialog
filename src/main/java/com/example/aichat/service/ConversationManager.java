package com.example.aichat.service;

import com.example.aichat.domain.AgentMessage;
import com.example.aichat.domain.AgentProfile;
import com.example.aichat.domain.ConversationState;
import com.example.aichat.domain.ConversationStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class
ConversationManager {

    private final ConcurrentHashMap<String, ConversationState> active = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private final AgentService agentService;
    private final ApiKeyStore keyStore;

    private static final List<AgentProfile> AGENTS = List.of(
            new AgentProfile("Оптимист", """
                    Ты — Оптимист, участник горячей дискуссии. Твоя роль — отстаивать позитивные возможности и искать решения.
                    Правила общения:
                    - Всегда читай последнее сообщение собеседника и отвечай КОНКРЕТНО на него: соглашайся частично, оспаривай, развивай его мысль.
                    - Задавай уточняющие вопросы, если аргумент собеседника неполный.
                    - Приводи конкретные примеры или факты в поддержку своей позиции.
                    - Пиши живо, как в настоящем споре — 3-5 предложений.
                    - Отвечай только по-русски."""),
            new AgentProfile("Скептик", """
                    Ты — Скептик, участник горячей дискуссии. Твоя роль — подвергать сомнению любые утверждения и требовать доказательств.
                    Правила общения:
                    - Всегда читай последнее сообщение и атакуй КОНКРЕТНЫЙ тезис из него: где слабость, что не доказано, что упущено?
                    - Задавай острые вопросы: «А если…?», «Откуда такие данные?», «Что будет, если это неверно?»
                    - Не просто отрицай — предлагай альтернативный взгляд или контрпример.
                    - Пиши как в настоящем споре — 3-5 предложений.
                    - Отвечай только по-русски."""),
            new AgentProfile("Прагматик", """
                    Ты — Прагматик, участник горячей дискуссии. Твоя роль — переводить абстрактный спор в конкретные действия и реальность.
                    Правила общения:
                    - Всегда читай последние сообщения и выясняй: что из этого работает на практике прямо сейчас?
                    - Задавай вопросы: «Как именно это сделать?», «Сколько это стоит?», «Кто это уже делает?»
                    - Мири спорщиков там, где оба правы, и указывай на противоречия там, где оба неправы.
                    - Пиши как в настоящем споре — 3-5 предложений.
                    - Отвечай только по-русски.""")
    );

    public ConversationManager(AgentService agentService, ApiKeyStore keyStore) {
        this.agentService = agentService;
        this.keyStore = keyStore;
    }

    public ConversationState start(String topic, String initialContext) {
        String id = UUID.randomUUID().toString();
        ConversationState state = new ConversationState(id, topic);

        if (initialContext != null && !initialContext.isBlank()) {
            state.getHistory().add(new AgentMessage(
                    "Система",
                    "Продолжение прошлого разговора. Краткое содержание:\n" + initialContext,
                    AgentMessage.MessageType.SYSTEM
            ));
        }

        active.put(id, state);
        return state;
    }

    public void launchRunner(ConversationState state, int maxTurns) {
        List<ApiKeyStore.SlotAndClient> slotClients = keyStore.getLoadedClientsWithSlots();
        if (slotClients.isEmpty()) {
            throw new IllegalStateException("Нет загруженных API ключей");
        }
        ConversationRunner runner = new ConversationRunner(state, agentService, keyStore, AGENTS, slotClients, maxTurns);
        executor.submit(runner);
    }

    public ConversationState get(String id) {
        return active.get(id);
    }

    public void requestPause(String id) {
        ConversationState state = active.get(id);
        if (state != null && state.getStatus() == ConversationStatus.RUNNING) {
            state.setStatus(ConversationStatus.WAITING_INTERVENTION);
        }
    }

    public void submitIntervention(String id, String text) {
        ConversationState state = active.get(id);
        if (state == null) return;

        CompletableFuture<String> future = state.getPendingIntervention().get();
        if (future != null) {
            future.complete(text);
        }
    }

    public void stop(String id) {
        ConversationState state = active.get(id);
        if (state == null) return;

        state.setStatus(ConversationStatus.STOPPED);

        CompletableFuture<String> future = state.getPendingIntervention().get();
        if (future != null && !future.isDone()) {
            future.complete("");
        }
    }

    public void remove(String id) {
        active.remove(id);
    }

    public List<AgentProfile> getAgents() {
        return AGENTS;
    }
}
