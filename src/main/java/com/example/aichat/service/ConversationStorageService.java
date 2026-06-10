package com.example.aichat.service;

import com.example.aichat.domain.SavedConversation;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

@Service
public class ConversationStorageService {

    // Папка, где лежат JSON-файлы с сохранёнными диалогами.
    private final Path storageDir = Paths.get("./saved_conversations");

    // Jackson - библиотека Spring Boot для JSON.
    // JavaTimeModule нужен, чтобы Jackson умел сериализовать Instant.
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    // @PostConstruct - метод вызывается после создания бина Spring'ом.
    @PostConstruct
    public void init() throws IOException {
        if (!Files.exists(storageDir)) {
            Files.createDirectories(storageDir);
        }
    }

    public void save(SavedConversation conv) throws IOException {
        Path file = storageDir.resolve(conv.id() + ".json");
        mapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), conv);
    }

    /**
     * Список всех сохранённых диалогов, новые сверху.
     */
    public List<SavedConversation> list() throws IOException {
        List<SavedConversation> result = new ArrayList<>();
        // try-with-resources: Stream закроется автоматически
        try (Stream<Path> files = Files.list(storageDir)) {
            for (Path p : files.toList()) {
                if (p.toString().endsWith(".json")) {
                    result.add(mapper.readValue(p.toFile(), SavedConversation.class));
                }
            }
        }
        result.sort(Comparator.comparing(SavedConversation::savedAt).reversed());
        return result;
    }

    public SavedConversation load(String id) throws IOException {
        Path file = storageDir.resolve(id + ".json");
        if (!Files.exists(file)) return null;
        return mapper.readValue(file.toFile(), SavedConversation.class);
    }
}
