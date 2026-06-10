package com.example.aichat.service;

import com.example.aichat.domain.AgentMessage;
import com.example.aichat.domain.AgentProfile;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AgentService {

    public record GenerateResult(String content, long promptTokens, long completionTokens) {}

    private final ApiKeyStore keyStore;

    public AgentService(ApiKeyStore keyStore) {
        this.keyStore = keyStore;
    }

    public GenerateResult generateReply(AgentProfile profile, List<AgentMessage> history,
                                        String topic, ChatClient chatClient) {
        String transcript = formatHistory(history);
        String lastMessage = extractLastAgentMessage(history);
        ChatResponse response = chatClient.prompt()
                .system(profile.systemPrompt())
                .user("""
                        Тема дискуссии: %s

                        История разговора:
                        %s

                        %s

                        Твой ход, %s. Ответь конкретно на последнее сказанное — задай вопрос, оспорь тезис или развей мысль. \
                        Веди живой диалог, не просто излагай своё мнение. \
                        Только текст, без своего имени в начале.
                        """.formatted(topic, transcript, lastMessage, profile.name()))
                .call()
                .chatResponse();
        return toResult(response);
    }

    private String extractLastAgentMessage(List<AgentMessage> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            AgentMessage m = history.get(i);
            if (m.type() == AgentMessage.MessageType.AGENT || m.type() == AgentMessage.MessageType.USER) {
                return "Последнее сообщение (на него нужно отреагировать): " + m.speakerName() + ": " + m.text();
            }
        }
        return "Ты начинаешь дискуссию первым — задай вопрос или выскажи позицию по теме.";
    }

    public GenerateResult acknowledgeIntervention(AgentProfile profile, List<AgentMessage> history,
                                                  String userIntervention, ChatClient chatClient) {
        ChatResponse response = chatClient.prompt()
                .system(profile.systemPrompt())
                .user("Пользователь только что вмешался в разговор со словами:\n\""
                        + userIntervention + "\"\n\n"
                        + "Кратко (одно предложение) подтверди от имени " + profile.name()
                        + ", что замечание принято, и обещай учесть его дальше.")
                .call()
                .chatResponse();
        return toResult(response);
    }

    ChatClient getChatClient() {
        return keyStore.getAnyClient();
    }

    private GenerateResult toResult(ChatResponse response) {
        String content = response.getResult().getOutput().getText();
        Usage usage = response.getMetadata().getUsage();
        long prompt = usage != null && usage.getPromptTokens() != null ? usage.getPromptTokens() : 0;
        long completion = usage != null && usage.getCompletionTokens() != null ? usage.getCompletionTokens() : 0;
        return new GenerateResult(content, prompt, completion);
    }

    private String formatHistory(List<AgentMessage> history) {
        StringBuilder sb = new StringBuilder();
        for (AgentMessage msg : history) {
            sb.append(msg.speakerName()).append(": ").append(msg.text()).append("\n");
        }
        return sb.toString();
    }
}
