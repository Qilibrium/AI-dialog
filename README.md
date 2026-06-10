# AI Agents Dialog

Веб-приложение на Spring Boot, в котором 2–3 AI-агента ведут живую дискуссию на заданную тему. Каждый агент использует свой API-ключ и отвечает на реплики собеседников. Пользователь наблюдает диалог в реальном времени, может вмешаться, поставить паузу, остановить и сохранить итог.

## Возможности

- **Мультипровайдерность** — каждый из трёх агентов подключается к своему AI-провайдеру
- **Живой диалог** — агенты читают историю и отвечают конкретно на последнее сообщение, задают вопросы, оспаривают
- **Реальное время** — реплики появляются через Server-Sent Events (SSE)
- **Счётчик токенов** — панель справа показывает расход токенов по каждому провайдеру
- **Цветовая маркировка** — Оптимист (зелёный), Скептик (красный), Прагматик (жёлтый)
- **Пауза** — напиши `Pause`, добавь замечание, агенты учтут его и продолжат
- **Сохранение** — агент подводит итог (summary + тезисы) в JSON, диалог можно продолжить позже

## Поддерживаемые провайдеры

| Провайдер | Формат ключа | Модель по умолчанию |
|---|---|---|
| OpenAI | `sk-...` / `sk-proj-...` | gpt-4o-mini |
| Anthropic | `sk-ant-...` | claude-haiku-4-5-20251001 |
| Google Gemini | `AIza...` | gemini-2.5-flash |
| Groq | `gsk_...` | llama-3.1-8b-instant |
| DeepSeek | выбрать вручную | deepseek-chat |

Провайдер определяется **автоматически** по префиксу ключа при вводе. Можно выбрать вручную через dropdown (нужно для DeepSeek и нестандартных форматов).

## Стек

- Java 21, Spring Boot 3.4
- Spring AI 1.0.0 (OpenAI + Anthropic)
- Thymeleaf + ванильный JS

## Требования

- JDK 21+
- Maven 3.9+
- API-ключ хотя бы одного из поддерживаемых провайдеров

## Запуск

```bash
mvn spring-boot:run
```

Открой **http://localhost:8080**

## Как пользоваться

1. Выбери провайдера в dropdown (или оставь **Авто**), введи API-ключ и нажми **LOAD** — кнопка позеленеет
2. Повтори для второго/третьего агента при необходимости
3. Введи тему дискуссии и количество реплик
4. Нажми **START** — агенты начнут обсуждение
5. **Пауза**: напиши `Pause` → Send → напиши замечание → Send
6. **Остановка**: нажми **Stop** → выбери **Сохранить** или **Удалить**

## Структура проекта

```
src/main/java/com/example/aichat/
  domain/      — AgentMessage, AgentProfile, ConversationState, ...
  service/     — AgentService, ApiKeyStore, ConversationManager,
                 ConversationRunner, ProviderClientFactory,
                 SummarizationService, ConversationStorageService
  controller/  — ConversationController, ApiKeyController
src/main/resources/
  templates/   — index.html, chat.html
  application.properties
```

## Архитектура

- API-ключи валидируются через `GET /models` (без генерации, без расхода токенов)
- `ConversationRunner` крутит цикл диалога в отдельном потоке (`ExecutorService`)
- Каждый агент использует свой `ChatClient`, созданный из загруженного ключа
- Реплики уходят клиенту через `SseEmitter`
- Пауза реализована через `CompletableFuture`: runner блокируется на `.get()`, контроллер вызывает `.complete(text)`
- Токены считаются из `ChatResponse.getMetadata().getUsage()` и хранятся в `ApiKeyStore` (LongAdder)
