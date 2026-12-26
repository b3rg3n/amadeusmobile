# 01. Карта переноса Electron → Android

Срез Amadeus `3a72312`. Контракт — `src/shared/amadeus.ts` (52 метода, включая подписки). В таблицах указаны имена файлов в `src/renderer/src/` без `.ts`/`.tsx`, остальные пути от `src/`. Номера — задачи [плана](../PLAN.md). Последняя колонка — критерии для этапа 19, а не результаты тестов. События IPC на Android заменяются состоянием ViewModel и потоками репозитория, не отдельным IPC-сервером.

## Первый чат и история

| Задача | Electron: файл → метод или действие | Android | Проверка позже |
|---|---|---|---|
| 02, C2 | index → боковая панель, окна настроек; dialog → `onNativeDialog` | Drawer, Navigation, системный выбор через Activity Result | Назад закрывает верхнее окно, отмена выбора возвращает фокус |
| 03, A4 | use-workspace → `loadWorkspace`, `selectWorkspace`, `onHistoryError`; text-drafts | Room: проект, сессия, черновик; повтор чтения | После перезапуска выбран прежний чат; ошибка чтения не создаёт пустую историю поверх старой |
| 04, 08 | connection-settings, api-key-row → `connections`, `saveConnection` | Профили, ключи под защитой Keystore; адрес LM Studio задаётся явно | При смене профиля ключ не попадает на чужой адрес |
| 04, 06, B3 | model-picker, model-default, model-sync, composer-generation → `providerModels`, `updatePreferences` | Каталог, избранное, фоновая модель и параметры сессии | Смена провайдера не сбрасывает выбор для предыдущего |
| 05, A5 | use-workspace, answer-stream → `startChat`, `stopChat`, `onChatEvent`; main/chat-runner.ts, main/providers/generation.ts | Поток по `(sessionId, runId)`; `text` дописывает ответ, `done`, `cancelled`, `error` завершают | После поворота нет второго запроса; поздний фрагмент не попадает в другой чат |
| 06, B4 | session-dialog, use-workspace → `createSession`, `renameSession`, `deleteSession`, `onSessionTitle`; index → архив | Список, автозаголовок, меню, подтверждение удаления | Ручной заголовок приоритетнее позднего автоматического; удаление меняет выбор |
| 07, B5 | session-feed, message-markdown, use-feed-scroll, feed-cache → `copyText`, `openMessageLink` | Ленивая лента, Markdown, буфер, внешние HTTP(S)-ссылки | Код копируется без ограждений, прокрутка вверх не прерывается потоком |
| 07, 11 | context-meter, session-feed → события `usage`, `activity` | Счётчик контекста и журнал действий | Токены привязаны к запуску, журнал не становится текстом ответа |
| 09, B6 | use-attachments, attachment-list → `pasteAttachments`, добавление и удаление | Picker, ContentResolver, буфер, предпросмотр | Превышение лимита или отзыв доступа не стирает черновик |
| 10, C4 | billing, billing-history, expense-report → `setBillingProvider`, `refreshBilling`, `onBilling`, `listBillingHistory` | Баланс, история PlusVibe и Polza, отчёт по валютам | Запоздалое обновление не меняет чужой баланс, повтор импорта не удваивает итог |

## Аккаунт и данные

`account` — один метод для нескольких сценариев (`shared/account.ts`, `shared/account-data.ts`), а не один HTTP-маршрут. Контракты MVP — в [API.md](API.md).

| Задача | Electron | Android | Проверка позже |
|---|---|---|---|
| A2, C3 | account-settings, avatar → `account` | Регистрация, вход, профиль, аватар, смена пароля, устройства, выход здесь/везде, забыть локальную сессию | Выход с телефона не завершает сессию ПК без явного выбора |
| A3, A5 | use-cloud-index, chat-transfer, compare-chat → `onChatTransfer`, автосинхронизация, пакетная загрузка, сравнение, восстановление | Индекс, очередь, прогресс, сравнение веток до замены | Конфликт оставляет обе версии; старые локальные чаты не уходят без согласия |
| A3, 08 | server-data, server-record, cloud-providers → списки, правка, удаление, предпочтения и перенос ключа | Раздел управления серверными данными; перенос ключа вне MVP | Синхронизированная пара не редактируется как отдельное сообщение; `hasKey` не считается ключом |
| B1, B2 | memory-card, history-memory, history-plan, index → `onSuggestion`, фильтр, закрепление, анализ истории | Карточка принятия факта, предпросмотр пакета, переключатели промпта и памяти | Отклонение не меняет профиль, предложение другого владельца скрыто |
| B6 | media-settings → согласие, квота, прогресс, список, скачивание, удаление | Менеджер вложений | До согласия нет фоновой передачи; удаление требует подтверждения |
| C3 | chat-backup → `chatBackup` | Экспорт и восстановление через системный выбор документа; совместимость форматов проверить отдельно | Повреждённый архив не заменяет рабочую базу |

## Проекты, инструменты и ПК

| Задача | Electron | Android | Проверка позже |
|---|---|---|---|
| 11, 12 | index, search-settings, advanced-settings; main/tool-permissions.ts | Раздельные права пяти режимов, настройки поиска, лимит шагов | Plan не пишет, Web не выполняет команды, отмена завершает цикл |
| 13, B2 | project-dialog, project-analysis, cloud-project → `openProject`, `changeProject`, скрытие, память проекта, анализ | SAF и разрешение на дерево, облачное описание отдельно от пути | Отзыв разрешения требует повторного выбора; путь ПК не открывается как URI |
| 14 | edit-preview-card → `decideEdit`, события `editPreview`, `editOutcome` | Сравнение, подтверждение записи; создание, перенос, удаление только при поддержке провайдером документов | Отказ и изменение оригинала блокируют запись; без корзины не подменять удаление необратимым |
| 15 | commit-button → `commitProject`; main/system-command.ts → `run_command`; Agent → `run_terminal` | Git commit/push и терминал ПК требуют отдельного исполнителя. Локально только явно поддержанные системные действия | Без ПК нет запуска PowerShell или Git на ПК; до подтверждения видна цель |

## Диктовка и оболочка

| Задача | Electron | Android | Проверка позже |
|---|---|---|---|
| 16, B7 | use-dictation, dictation-audio, continuous-dictation → `dictationAvailable`, `transcribeDictation`, `cancelDictation`, `onDictationShutdown` | Микрофон по разрешению, запись фрагментами, остановка при закрытии | Отмена освобождает микрофон, поздний текст не вставляется в новый чат |
| 17 | dictation-settings → `dictationHardware`, `getWhisperStatus`, `onWhisperStatus`, `unloadWhisper` | JNI, CPU, опциональное ускорение, статус памяти | Без Vulkan доступен CPU, выгрузка меняет статус |
| 17 | dictation-settings → `listWhisperModels`, `downloadWhisperModel`, `cancelWhisperDownload`, `deleteWhisperModel`, `onWhisperProgress` | Каталог и локальные файлы | Неполная загрузка не считается установленной |
| 18, C2 | appearance-settings, wallpaper, settings-writer → `loadSettings`, `saveSettings`, `supportsSystemBackground` | DataStore, фон и темы Compose без зависимости от оконных эффектов ПК | Отмена не сохраняет изменения, фон читаем без размытия |
| 19 | diagnostics → `getSystemName`, `getVersion`, `diagnostics`, `discordStatus` | Сведения Android и версии без секретов; Discord RPC только на ПК | Нет токенов в отчёте и ложного статуса RPC |
| 19 | update-button → `update`, `onUpdate` | Каналы stable/rc и установщик Electron не переносить; обновление через выбранный канал Android | Не предлагать скачать пакет ПК |
