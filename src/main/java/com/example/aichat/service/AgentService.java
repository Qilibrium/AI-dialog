package com.example.aichat.service;

import com.example.aichat.domain.AgentMessage;
import com.example.aichat.domain.AgentProfile;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AgentService {

    // ChatClient — главный объект Spring AI для общения с LLM.
    private final ChatClient chatClient;

    // Spring AI предоставляет готовый ChatClient.Builder как бин.
    // Это constructor injection: Spring сам подставит зависимость.
    public AgentService(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    /**
     * Обычная реплика от имени агента, с учётом всей истории.
     */
    public String generateReply(AgentProfile profile, List<AgentMessage> history) {
        String transcript = formatHistory(history);

        return chatClient.prompt()
                .system(profile.systemPrompt())
                .user("История разговора:\n" + transcript
                        + "\n\nТвой ход. Ответь от имени " + profile.name()
                        + " коротко (2-3 предложения), только текст без префикса с именем.")
                .call()
                .content();
    }

    /**
     * Короткое подтверждение, что агент услышал вмешательство пользователя.
     */
    public String acknowledgeIntervention(AgentProfile profile,
                                          List<AgentMessage> history,
                                          String userIntervention) {
        return chatClient.prompt()
                .system(profile.systemPrompt())
                .user("Пользователь только что вмешался в разговор со словами:\n\""
                        + userIntervention + "\"\n\n"
                        + "Кратко (одно предложение) подтверди от имени " + profile.name()
                        + ", что замечание принято, и обещай учесть его дальше.")
                .call()
                .content();
    }

    private String formatHistory(List<AgentMessage> history) {
        StringBuilder sb = new StringBuilder();
        for (AgentMessage msg : history) {
            sb.append(msg.speakerName()).append(": ").append(msg.text()).append("\n");
        }
        return sb.toString();
    }

    // Доступ к ChatClient изнутри пакета — нужен для SummarizationService.
    ChatClient getChatClient() {
        return chatClient;
    }
}
