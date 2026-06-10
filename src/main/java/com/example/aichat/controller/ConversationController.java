package com.example.aichat.controller;

import com.example.aichat.domain.ConversationState;
import com.example.aichat.domain.SavedConversation;
import com.example.aichat.service.ConversationManager;
import com.example.aichat.service.ConversationStorageService;
import com.example.aichat.service.SummarizationService;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

@Controller
public class ConversationController {

    private final ConversationManager manager;
    private final SummarizationService summarizer;
    private final ConversationStorageService storage;

    public ConversationController(ConversationManager manager,
                                  SummarizationService summarizer,
                                  ConversationStorageService storage) {
        this.manager = manager;
        this.summarizer = summarizer;
        this.storage = storage;
    }

    // --- Страницы ---

    @GetMapping("/")
    public String index(Model model) throws IOException {
        model.addAttribute("saved", storage.list());
        return "index";
    }

    @PostMapping("/start")
    public String start(@RequestParam String topic,
                        @RequestParam(defaultValue = "10") int turns,
                        @RequestParam(required = false) String continueFrom,
                        Model model) throws IOException {
        // Если выбран сохранённый диалог - подкладываем его summary как контекст
        String initialContext = null;
        String finalTopic = topic;
        if (continueFrom != null && !continueFrom.isBlank()) {
            SavedConversation saved = storage.load(continueFrom);
            if (saved != null) {
                finalTopic = saved.topic();
                initialContext = saved.summary() + "\n\nКлючевые тезисы:\n- "
                        + String.join("\n- ", saved.keyPoints());
            }
        }

        // Ограничиваем число реплик
        int safeTurns = Math.min(Math.max(turns, 1), 30);

        ConversationState state = manager.start(finalTopic, initialContext);
        model.addAttribute("conversationId", state.getId());
        model.addAttribute("topic", finalTopic);
        model.addAttribute("maxTurns", safeTurns);
        return "chat";
    }

    // --- SSE-стрим ---

    @GetMapping(path = "/stream/{id}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String id, @RequestParam int turns) {
        ConversationState state = manager.get(id);
        if (state == null) {
            SseEmitter dead = new SseEmitter(0L);
            dead.complete();
            return dead;
        }

        // Таймаут 30 минут
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L);
        state.setEmitter(emitter);

        // Запускаем runner ТОЛЬКО когда фронт подключился - иначе первые реплики потеряются
        manager.launchRunner(state, turns);

        return emitter;
    }

    // --- Команды управления ---

    @PostMapping("/pause/{id}")
    @ResponseBody
    public String pause(@PathVariable String id) {
        manager.requestPause(id);
        return "ok";
    }

    @PostMapping("/intervene/{id}")
    @ResponseBody
    public String intervene(@PathVariable String id, @RequestParam String text) {
        manager.submitIntervention(id, text);
        return "ok";
    }

    @PostMapping("/stop/{id}")
    @ResponseBody
    public String stop(@PathVariable String id) {
        manager.stop(id);
        return "ok";
    }

    @PostMapping("/save/{id}")
    @ResponseBody
    public SavedConversation save(@PathVariable String id) throws IOException {
        ConversationState state = manager.get(id);
        if (state == null) throw new IllegalStateException("Не найден диалог " + id);

        SavedConversation saved = summarizer.summarize(state);
        storage.save(saved);
        manager.remove(id);
        return saved;
    }

    @PostMapping("/delete/{id}")
    @ResponseBody
    public String delete(@PathVariable String id) {
        manager.remove(id);
        return "ok";
    }
}
