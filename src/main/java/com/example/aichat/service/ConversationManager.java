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
public class ConversationManager {

    // ConcurrentHashMap - потокобезопасная Map. Несколько пользователей
    // одновременно могут читать и писать.
    private final ConcurrentHashMap<String, ConversationState> active = new ConcurrentHashMap<>();

    // Пул потоков для запуска диалогов. Каждый активный диалог занимает один поток.
    // Для production лучше newFixedThreadPool с явным лимитом - чтобы 100 пользователей
    // не подняли 100 потоков.
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private final AgentService agentService;

    // Список агентов-участников. Хардкод для простоты;
    // позже можно вынести в @ConfigurationProperties или в БД.
    private static final List<AgentProfile> AGENTS = List.of(
            new AgentProfile("Оптимист",
                    "Ты оптимист. Видишь возможности в любой ситуации. Отвечай по-русски, 2-3 предложения."),
            new AgentProfile("Скептик",
                    "Ты скептик. Сомневаешься, требуешь доказательств. Отвечай по-русски, 2-3 предложения."),
            new AgentProfile("Прагматик",
                    "Ты прагматик. Тебя волнует только то, что работает на практике. Отвечай по-русски, 2-3 предложения.")
    );

    public ConversationManager(AgentService agentService) {
        this.agentService = agentService;
    }

    /**
     * Создаёт новый диалог. Runner здесь НЕ запускается - он стартует,
     * когда фронт подключится к SSE (см. launchRunner).
     */
    public ConversationState start(String topic, String initialContext) {
        String id = UUID.randomUUID().toString();
        ConversationState state = new ConversationState(id, topic);

        // Если есть контекст из сохранённого диалога - добавляем как первое сообщение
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

    /**
     * Запускает runner. Зовётся, когда SseEmitter уже готов.
     */
    public void launchRunner(ConversationState state, int maxTurns) {
        ConversationRunner runner = new ConversationRunner(state, agentService, AGENTS, maxTurns);
        executor.submit(runner);
    }

    public ConversationState get(String id) {
        return active.get(id);
    }

    /**
     * Запросить паузу. Меняет статус, runner на следующей итерации заблокируется.
     */
    public void requestPause(String id) {
        ConversationState state = active.get(id);
        if (state != null && state.getStatus() == ConversationStatus.RUNNING) {
            state.setStatus(ConversationStatus.WAITING_INTERVENTION);
        }
    }

    /**
     * Отправить интервенцию. Разблокирует runner, передав ему текст.
     */
    public void submitIntervention(String id, String text) {
        ConversationState state = active.get(id);
        if (state == null) return;

        CompletableFuture<String> future = state.getPendingIntervention().get();
        if (future != null) {
            future.complete(text);
        }
    }

    /**
     * Полная остановка. Если runner на паузе - разблокируем его пустой строкой,
     * статус STOPPED заставит цикл выйти.
     */
    public void stop(String id) {
        ConversationState state = active.get(id);
        if (state == null) return;

        state.setStatus(ConversationStatus.STOPPED);

        CompletableFuture<String> future = state.getPendingIntervention().get();
        if (future != null && !future.isDone()) {
            future.complete("");
        }
    }

    /**
     * Удалить state из памяти. Зовётся после Save или Delete.
     */
    public void remove(String id) {
        active.remove(id);
    }

    public List<AgentProfile> getAgents() {
        return AGENTS;
    }
}
