# AI Agents Dialog

Веб-приложение на Spring Boot, в котором 2–3 AI-агента ведут диалог между собой. Пользователь видит разговор в реальном времени, может вмешаться, поставить на паузу, остановить и сохранить итог.

## Возможности

- Диалог нескольких агентов (Оптимист, Скептик, Прагматик) на заданную тему
- Реплики появляются в реальном времени через Server-Sent Events (SSE)
- Пауза: пользователь пишет `Pause`, добавляет своё замечание, агенты подтверждают и продолжают с учётом правки
- Stop: остановка диалога с выбором — сохранить или удалить историю
- Сохранение: один из агентов подводит итог (summary + ключевые тезисы), результат пишется в JSON
- Продолжение сохранённого диалога: при следующем запуске резюме подкладывается как контекст

## Стек

- Java 21, Spring Boot 3.4
- Spring AI (OpenAI-совместимый клиент)
- Thymeleaf + ванильный JS на фронте
- LM Studio как локальный LLM-сервер (или любой OpenAI-совместимый endpoint)

## Требования

- JDK 21+
- Maven 3.9+
- LM Studio с запущенным локальным сервером и загруженной моделью (по умолчанию `qwen3-30b-instruct`)

## Настройка LM Studio

1. Открой LM Studio, вкладку **Local Server**.
2. Загрузи модель (например, Qwen) и нажми **Start Server** — поднимется endpoint на `http://localhost:1234/v1`.
3. Скопируй точное имя модели из LM Studio в `src/main/resources/application.properties`:

```properties
spring.ai.openai.base-url=http://localhost:1234/v1
spring.ai.openai.api-key=lm-studio
spring.ai.openai.chat.options.model=qwen3-30b-instruct
spring.ai.openai.chat.options.temperature=0.8
```

## Запуск

```bash
mvn spring-boot:run
```

Открой http://localhost:8080

## Как пользоваться

1. Введи тему и количество реплик, нажми **Запустить**.
2. Смотри, как агенты обсуждают тему в реальном времени.
3. Чтобы вмешаться: напиши `Pause` и Send → дождись подтверждения паузы → напиши своё замечание → Send. Агенты подтвердят и продолжат с учётом правки.
4. Чтобы закончить: нажми **Stop**, затем выбери **Сохранить** (агент подведёт итог в JSON) или **Удалить**.
5. Сохранённый диалог появится в выпадающем списке на главной — его можно продолжить.

## Структура проекта

```
src/main/java/com/example/aichat/
  domain/      — записи данных (AgentMessage, AgentProfile, ConversationState, ...)
  service/     — AgentService, ConversationManager, ConversationRunner,
                 SummarizationService, ConversationStorageService
  controller/  — ConversationController (REST + SSE)
src/main/resources/
  templates/   — index.html, chat.html
  application.properties
```

## Как это работает (кратко)

- `ConversationRunner` крутит цикл диалога в отдельном потоке (`ExecutorService`).
- Реплики уходят клиенту через `SseEmitter`.
- Пауза реализована через `CompletableFuture`: runner блокируется на `.get()`, контроллер при интервенции зовёт `.complete(text)`.
- Статус диалога хранится в `volatile`-поле, реестр активных диалогов — в `ConcurrentHashMap`.

## Дальнейшие улучшения

- Стриминг реплик по словам (`ChatClient.stream()` вместо `.call()`)
- Хранение в БД (PostgreSQL + JPA) вместо JSON-файлов
- Spring Security и привязка диалогов к пользователю
- `ThreadPoolExecutor` с лимитом вместо `newCachedThreadPool`
