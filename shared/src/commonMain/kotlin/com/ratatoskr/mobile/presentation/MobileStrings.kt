package com.ratatoskr.mobile.presentation

enum class MobileLocale {
    English,
    Russian,
}

enum class MobileStringKey {
    SearchTitle,
    SearchAction,
    SearchHint,
    SearchQueryLabel,
    SearchInvalid,
    SearchLoading,
    SearchEmpty,
    SearchUnavailable,
    SearchOffline,
    SearchRetry,
    SearchRepairPairing,
    SearchResults,
    SearchLoadMore,
    SearchLoadingMore,
    SearchRead,
    SearchUnread,
    SearchRelevance,
    NotificationsTitle,
    NotificationsIntegrationPending,
    NotificationsDisabled,
    NotificationsPermissionRequired,
    NotificationsDenied,
    NotificationsEnabling,
    NotificationsEnabled,
    NotificationsEnableAction,
    NotificationsDisableAction,
    NotificationsPairDevice,
    RepositoryOpening,
    Back,
    UnsentTitle,
    UnsentWaiting,
    UnsentSending,
    UnsentRetrying,
    UnsentServerStorageFull,
    UnsentPairingRequired,
    UnsentTooLarge,
    UnsentUnsupportedFile,
    UnsentLocalFile,
    UnsentRefused,
    UnsentUnreadableAnswer,
    UnsentGaveUp,
    OperationOpenAnalysis,
    OperationCancelAction,
    OperationCancelExplanation,
    OperationCancelConfirm,
    OperationCancelKeep,
    OperationCancelSending,
    OperationCancelRequested,
    OperationCancelNotPossible,
    OperationCancelFailed,
    LibraryLoading,
    LibraryUnavailable,
    LibraryNotFound,
    LibraryOffline,
    LibraryFailed,
    LibraryRetry,
    LibraryLoadMore,
    LibraryLoadMoreFailed,
    LibraryUntitled,
    ReaderSource,
    ReaderSourceOpen,
    ReaderSourceNotOpened,
    ReaderAnalyzedBy,
    ReaderAnalysis,
    ReaderUnknownAnalysis,
    ReaderLimitLittleText,
    ReaderLimitNoReadme,
    ReaderKeyPoints,
    ReaderDecisions,
    ReaderTopics,
    ReaderExcerpt,
    ReaderDocument,
    ReaderDocumentMore,
    ReaderDocumentEmpty,
    ReaderDocumentFailed,
    ReaderNotSeen,
    ReaderSeenAgain,
    ReaderUnknownBlock,
    ReaderRoleUser,
    ReaderRoleAssistant,
    ReaderRoleSystem,
    ReaderRoleTool,
    ReaderRoleUnknown,
    ReaderFavoriteAdd,
    ReaderFavoriteRemove,
    ReaderMarkRead,
    ReaderMarkUnread,
    ReaderNoTags,
    ReaderChangeTags,
    ReaderTagAdd,
    ReaderTagRemove,
    ReaderTagCreate,
    ReaderAddToCollection,
    ReaderCollectionAdd,
    ReaderCollectionAdded,
    TagsTitle,
    TagsEmpty,
    TagsNewName,
    TagsDeleteExplanation,
    TagsLimitReached,
    CollectionsTitle,
    CollectionsEmpty,
    CollectionsNewName,
    CollectionsDeleteExplanation,
    CollectionItemRemove,
    ItemsEmpty,
    ItemWithoutAnalysis,
    NameCreate,
    NameRename,
    NameSave,
    NameKeep,
    NameDelete,
    NameDeleteConfirm,
    NameInvalid,
    NameTaken,
    ChangeFailed,
    ChangeOutcomeUnknown,
}

object MobileStrings {
    fun value(
        key: MobileStringKey,
        locale: MobileLocale,
    ): String =
        when (locale) {
            MobileLocale.English -> english(key)
            MobileLocale.Russian -> russian(key)
        }

    private fun english(key: MobileStringKey): String =
        when (key) {
            MobileStringKey.SearchTitle -> "Search"
            MobileStringKey.SearchAction -> "Search"
            MobileStringKey.SearchHint -> "Search the Ratatoskr library"
            MobileStringKey.SearchQueryLabel -> "Search"
            MobileStringKey.SearchInvalid -> "Enter 1–512 characters"
            MobileStringKey.SearchLoading -> "Searching…"
            MobileStringKey.SearchEmpty -> "No matches for this search"
            MobileStringKey.SearchUnavailable -> "Search is unavailable on this Ratatoskr instance"
            MobileStringKey.SearchOffline -> "Search is offline"
            MobileStringKey.SearchRetry -> "Retry search"
            MobileStringKey.SearchRepairPairing -> "Pair this device again"
            MobileStringKey.SearchResults -> "Live Platform search results"
            MobileStringKey.SearchLoadMore -> "Load more"
            MobileStringKey.SearchLoadingMore -> "Loading more…"
            MobileStringKey.SearchRead -> "Read"
            MobileStringKey.SearchUnread -> "Unread"
            MobileStringKey.SearchRelevance -> "Relevance"
            MobileStringKey.NotificationsTitle -> "Operation notifications"
            MobileStringKey.NotificationsIntegrationPending ->
                "Server completion notifications are integration pending. No permission or push token is requested."
            MobileStringKey.NotificationsDisabled -> "Operation notifications are disabled."
            MobileStringKey.NotificationsPermissionRequired -> "Notification permission is required."
            MobileStringKey.NotificationsDenied -> "Notification permission is denied. Open system settings to change it."
            MobileStringKey.NotificationsEnabling -> "Enabling operation notifications…"
            MobileStringKey.NotificationsEnabled -> "Operation notifications are enabled."
            MobileStringKey.NotificationsEnableAction -> "Enable notifications"
            MobileStringKey.NotificationsDisableAction -> "Disable notifications"
            MobileStringKey.NotificationsPairDevice -> "Pair this device to configure notifications."
            MobileStringKey.RepositoryOpening -> "Opening repository…"
            MobileStringKey.Back -> "Back"
            MobileStringKey.UnsentTitle -> "Not sent yet"
            MobileStringKey.UnsentWaiting -> "Waits on this device."
            MobileStringKey.UnsentSending -> "Is being sent."
            MobileStringKey.UnsentRetrying -> "Could not be sent. Ratatoskr tries again."
            MobileStringKey.UnsentServerStorageFull ->
                "Your server has no room for this file now. Ratatoskr tries again later."
            MobileStringKey.UnsentPairingRequired -> "Pair this device to send it."
            MobileStringKey.UnsentTooLarge -> "Your server refused it: the file is too large."
            MobileStringKey.UnsentUnsupportedFile -> "Your server refused it: only a PDF file can be saved."
            MobileStringKey.UnsentLocalFile -> "The copy on this device is missing or changed. Share the file again."
            MobileStringKey.UnsentRefused -> "Your server refused it, so it was not saved. You can share it again."
            MobileStringKey.UnsentUnreadableAnswer ->
                "The app could not read the answer of your server. Check the operations before you share it again."
            MobileStringKey.UnsentGaveUp -> "Could not be sent after many attempts. Share it again."
            MobileStringKey.OperationOpenAnalysis -> "Open the analysis"
            MobileStringKey.OperationCancelAction -> "Stop the operation"
            MobileStringKey.OperationCancelExplanation ->
                "The operation ends without the rest of its result. What is saved stays."
            MobileStringKey.OperationCancelConfirm -> "Stop it now"
            MobileStringKey.OperationCancelKeep -> "Let it run"
            MobileStringKey.OperationCancelSending -> "Asking Platform to stop…"
            MobileStringKey.OperationCancelRequested ->
                "You asked to stop it. It runs until the service confirms the stop."
            MobileStringKey.OperationCancelNotPossible -> "This operation cannot be stopped any more."
            MobileStringKey.OperationCancelFailed -> "Platform did not confirm the request to stop. You can try again."
            MobileStringKey.LibraryLoading -> "Loading…"
            MobileStringKey.LibraryUnavailable -> "Library is unavailable on this Ratatoskr instance"
            MobileStringKey.LibraryNotFound -> "This is no longer available"
            MobileStringKey.LibraryOffline -> "Library is offline"
            MobileStringKey.LibraryFailed -> "Library could not be loaded"
            MobileStringKey.LibraryRetry -> "Retry"
            MobileStringKey.LibraryLoadMore -> "Load more"
            MobileStringKey.LibraryLoadMoreFailed -> "The next part could not be loaded"
            MobileStringKey.LibraryUntitled -> "Untitled"
            MobileStringKey.ReaderSource -> "Source"
            MobileStringKey.ReaderSourceOpen -> "Open source in browser"
            MobileStringKey.ReaderSourceNotOpened -> "No app could open this address"
            MobileStringKey.ReaderAnalyzedBy -> "Analyzed by"
            MobileStringKey.ReaderAnalysis -> "Analysis"
            MobileStringKey.ReaderUnknownAnalysis ->
                "This version of the app cannot show the analysis. The document is below."
            MobileStringKey.ReaderLimitLittleText -> "The post has little text of its own, so much is uncertain."
            MobileStringKey.ReaderLimitNoReadme ->
                "The repository had no README, so the analysis knows only its description."
            MobileStringKey.ReaderKeyPoints -> "Key points"
            MobileStringKey.ReaderDecisions -> "Decisions"
            MobileStringKey.ReaderTopics -> "Topics"
            MobileStringKey.ReaderExcerpt -> "Text that the analysis stands on"
            MobileStringKey.ReaderDocument -> "Document"
            MobileStringKey.ReaderDocumentMore -> "Load more of the document"
            MobileStringKey.ReaderDocumentEmpty -> "The document has no text"
            MobileStringKey.ReaderDocumentFailed -> "The document could not be loaded"
            MobileStringKey.ReaderNotSeen -> "The analysis did not see the text from here."
            MobileStringKey.ReaderSeenAgain -> "The analysis saw the text again from here."
            MobileStringKey.ReaderUnknownBlock -> "This version of the app cannot show this block."
            MobileStringKey.ReaderRoleUser -> "User"
            MobileStringKey.ReaderRoleAssistant -> "Assistant"
            MobileStringKey.ReaderRoleSystem -> "System"
            MobileStringKey.ReaderRoleTool -> "Tool"
            MobileStringKey.ReaderRoleUnknown -> "Unknown sender"
            MobileStringKey.ReaderFavoriteAdd -> "Add to favorites"
            MobileStringKey.ReaderFavoriteRemove -> "Remove from favorites"
            MobileStringKey.ReaderMarkRead -> "Mark read"
            MobileStringKey.ReaderMarkUnread -> "Mark unread"
            MobileStringKey.ReaderNoTags -> "none"
            MobileStringKey.ReaderChangeTags -> "Change tags"
            MobileStringKey.ReaderTagAdd -> "Add tag"
            MobileStringKey.ReaderTagRemove -> "Remove tag"
            MobileStringKey.ReaderTagCreate -> "Create and add the tag"
            MobileStringKey.ReaderAddToCollection -> "Add to a collection"
            MobileStringKey.ReaderCollectionAdd -> "Add to"
            MobileStringKey.ReaderCollectionAdded -> "Added to"
            MobileStringKey.TagsTitle -> "Tags"
            MobileStringKey.TagsEmpty -> "No tags yet"
            MobileStringKey.TagsNewName -> "New tag"
            MobileStringKey.TagsDeleteExplanation -> "The tag is removed from every analysis. The analyses stay."
            MobileStringKey.TagsLimitReached -> "An analysis can have at most 100 tags."
            MobileStringKey.CollectionsTitle -> "Collections"
            MobileStringKey.CollectionsEmpty -> "No collections yet"
            MobileStringKey.CollectionsNewName -> "New collection"
            MobileStringKey.CollectionsDeleteExplanation ->
                "The collection and its list are deleted. The analyses stay."
            MobileStringKey.CollectionItemRemove -> "Remove from the collection"
            MobileStringKey.ItemsEmpty -> "No analyses here yet"
            MobileStringKey.ItemWithoutAnalysis -> "no analysis"
            MobileStringKey.NameCreate -> "Create"
            MobileStringKey.NameRename -> "Rename"
            MobileStringKey.NameSave -> "Save the name"
            MobileStringKey.NameKeep -> "Keep as it is"
            MobileStringKey.NameDelete -> "Delete"
            MobileStringKey.NameDeleteConfirm -> "Delete now"
            MobileStringKey.NameInvalid -> "This name is empty or too long."
            MobileStringKey.NameTaken -> "This name is already used."
            MobileStringKey.ChangeFailed -> "The change was not saved."
            MobileStringKey.ChangeOutcomeUnknown ->
                "It is unknown whether the change was saved. Refresh before trying again."
        }

    private fun russian(key: MobileStringKey): String =
        when (key) {
            MobileStringKey.SearchTitle -> "Поиск"
            MobileStringKey.SearchAction -> "Найти"
            MobileStringKey.SearchHint -> "Поиск по библиотеке Ratatoskr"
            MobileStringKey.SearchQueryLabel -> "Запрос"
            MobileStringKey.SearchInvalid -> "Введите от 1 до 512 символов"
            MobileStringKey.SearchLoading -> "Идёт поиск…"
            MobileStringKey.SearchEmpty -> "По этому запросу ничего не найдено"
            MobileStringKey.SearchUnavailable -> "Поиск недоступен на этом экземпляре Ratatoskr"
            MobileStringKey.SearchOffline -> "Поиск недоступен без сети"
            MobileStringKey.SearchRetry -> "Повторить поиск"
            MobileStringKey.SearchRepairPairing -> "Повторно подключить устройство"
            MobileStringKey.SearchResults -> "Результаты поиска Platform"
            MobileStringKey.SearchLoadMore -> "Загрузить ещё"
            MobileStringKey.SearchLoadingMore -> "Загружаются новые результаты…"
            MobileStringKey.SearchRead -> "Прочитано"
            MobileStringKey.SearchUnread -> "Непрочитано"
            MobileStringKey.SearchRelevance -> "Релевантность"
            MobileStringKey.NotificationsTitle -> "Уведомления об операциях"
            MobileStringKey.NotificationsIntegrationPending ->
                "Серверные уведомления ещё не интегрированы. Разрешение и push-токен не запрашиваются."
            MobileStringKey.NotificationsDisabled -> "Уведомления об операциях выключены."
            MobileStringKey.NotificationsPermissionRequired -> "Требуется разрешение на уведомления."
            MobileStringKey.NotificationsDenied ->
                "Уведомления запрещены. Изменить разрешение можно в системных настройках."
            MobileStringKey.NotificationsEnabling -> "Уведомления об операциях включаются…"
            MobileStringKey.NotificationsEnabled -> "Уведомления об операциях включены."
            MobileStringKey.NotificationsEnableAction -> "Включить уведомления"
            MobileStringKey.NotificationsDisableAction -> "Выключить уведомления"
            MobileStringKey.NotificationsPairDevice -> "Подключите устройство, чтобы настроить уведомления."
            MobileStringKey.RepositoryOpening -> "Репозиторий открывается…"
            MobileStringKey.Back -> "Назад"
            MobileStringKey.UnsentTitle -> "Ещё не отправлено"
            MobileStringKey.UnsentWaiting -> "Ждёт на этом устройстве."
            MobileStringKey.UnsentSending -> "Отправляется."
            MobileStringKey.UnsentRetrying -> "Не удалось отправить. Ratatoskr повторит попытку."
            MobileStringKey.UnsentServerStorageFull ->
                "На сервере сейчас нет места для этого файла. Ratatoskr повторит попытку позже."
            MobileStringKey.UnsentPairingRequired -> "Подключите устройство, чтобы отправить."
            MobileStringKey.UnsentTooLarge -> "Сервер отказал: файл слишком большой."
            MobileStringKey.UnsentUnsupportedFile -> "Сервер отказал: сохранить можно только файл PDF."
            MobileStringKey.UnsentLocalFile ->
                "Копия на этом устройстве пропала или изменилась. Поделитесь файлом ещё раз."
            MobileStringKey.UnsentRefused -> "Сервер отказал, поэтому это не сохранено. Можно поделиться ещё раз."
            MobileStringKey.UnsentUnreadableAnswer ->
                "Приложение не смогло прочитать ответ сервера. Проверьте операции, прежде чем делиться ещё раз."
            MobileStringKey.UnsentGaveUp -> "Не удалось отправить после многих попыток. Поделитесь ещё раз."
            MobileStringKey.OperationOpenAnalysis -> "Открыть анализ"
            MobileStringKey.OperationCancelAction -> "Остановить операцию"
            MobileStringKey.OperationCancelExplanation ->
                "Операция завершится без остального результата. Сохранённое останется."
            MobileStringKey.OperationCancelConfirm -> "Остановить сейчас"
            MobileStringKey.OperationCancelKeep -> "Пусть работает"
            MobileStringKey.OperationCancelSending -> "Запрос на остановку отправляется…"
            MobileStringKey.OperationCancelRequested ->
                "Вы попросили остановить операцию. Она работает, пока сервис не подтвердит остановку."
            MobileStringKey.OperationCancelNotPossible -> "Эту операцию уже нельзя остановить."
            MobileStringKey.OperationCancelFailed ->
                "Platform не подтвердила запрос на остановку. Можно попробовать ещё раз."
            MobileStringKey.LibraryLoading -> "Загрузка…"
            MobileStringKey.LibraryUnavailable -> "Библиотека недоступна на этом экземпляре Ratatoskr"
            MobileStringKey.LibraryNotFound -> "Это больше недоступно"
            MobileStringKey.LibraryOffline -> "Библиотека недоступна без сети"
            MobileStringKey.LibraryFailed -> "Не удалось загрузить библиотеку"
            MobileStringKey.LibraryRetry -> "Повторить"
            MobileStringKey.LibraryLoadMore -> "Загрузить ещё"
            MobileStringKey.LibraryLoadMoreFailed -> "Не удалось загрузить следующую часть"
            MobileStringKey.LibraryUntitled -> "Без названия"
            MobileStringKey.ReaderSource -> "Источник"
            MobileStringKey.ReaderSourceOpen -> "Открыть источник в браузере"
            MobileStringKey.ReaderSourceNotOpened -> "Ни одно приложение не смогло открыть этот адрес"
            MobileStringKey.ReaderAnalyzedBy -> "Анализ выполнен"
            MobileStringKey.ReaderAnalysis -> "Анализ"
            MobileStringKey.ReaderUnknownAnalysis -> "Эта версия приложения не может показать анализ. Документ ниже."
            MobileStringKey.ReaderLimitLittleText ->
                "В публикации мало собственного текста, поэтому многое неопределённо."
            MobileStringKey.ReaderLimitNoReadme -> "В репозитории нет README, поэтому анализ знает только описание."
            MobileStringKey.ReaderKeyPoints -> "Главное"
            MobileStringKey.ReaderDecisions -> "Решения"
            MobileStringKey.ReaderTopics -> "Темы"
            MobileStringKey.ReaderExcerpt -> "Текст, на который опирается анализ"
            MobileStringKey.ReaderDocument -> "Документ"
            MobileStringKey.ReaderDocumentMore -> "Загрузить документ дальше"
            MobileStringKey.ReaderDocumentEmpty -> "В документе нет текста"
            MobileStringKey.ReaderDocumentFailed -> "Не удалось загрузить документ"
            MobileStringKey.ReaderNotSeen -> "Отсюда анализ не видел текста."
            MobileStringKey.ReaderSeenAgain -> "Отсюда анализ снова видел текст."
            MobileStringKey.ReaderUnknownBlock -> "Эта версия приложения не может показать этот блок."
            MobileStringKey.ReaderRoleUser -> "Пользователь"
            MobileStringKey.ReaderRoleAssistant -> "Ассистент"
            MobileStringKey.ReaderRoleSystem -> "Система"
            MobileStringKey.ReaderRoleTool -> "Инструмент"
            MobileStringKey.ReaderRoleUnknown -> "Неизвестный отправитель"
            MobileStringKey.ReaderFavoriteAdd -> "Добавить в избранное"
            MobileStringKey.ReaderFavoriteRemove -> "Убрать из избранного"
            MobileStringKey.ReaderMarkRead -> "Отметить прочитанным"
            MobileStringKey.ReaderMarkUnread -> "Отметить непрочитанным"
            MobileStringKey.ReaderNoTags -> "нет"
            MobileStringKey.ReaderChangeTags -> "Изменить теги"
            MobileStringKey.ReaderTagAdd -> "Добавить тег"
            MobileStringKey.ReaderTagRemove -> "Убрать тег"
            MobileStringKey.ReaderTagCreate -> "Создать и добавить тег"
            MobileStringKey.ReaderAddToCollection -> "Добавить в коллекцию"
            MobileStringKey.ReaderCollectionAdd -> "Добавить в"
            MobileStringKey.ReaderCollectionAdded -> "Добавлено в"
            MobileStringKey.TagsTitle -> "Теги"
            MobileStringKey.TagsEmpty -> "Тегов пока нет"
            MobileStringKey.TagsNewName -> "Новый тег"
            MobileStringKey.TagsDeleteExplanation -> "Тег исчезнет у всех анализов. Сами анализы останутся."
            MobileStringKey.TagsLimitReached -> "У анализа может быть не больше 100 тегов."
            MobileStringKey.CollectionsTitle -> "Коллекции"
            MobileStringKey.CollectionsEmpty -> "Коллекций пока нет"
            MobileStringKey.CollectionsNewName -> "Новая коллекция"
            MobileStringKey.CollectionsDeleteExplanation ->
                "Коллекция и её список будут удалены. Сами анализы останутся."
            MobileStringKey.CollectionItemRemove -> "Убрать из коллекции"
            MobileStringKey.ItemsEmpty -> "Здесь пока нет анализов"
            MobileStringKey.ItemWithoutAnalysis -> "нет анализа"
            MobileStringKey.NameCreate -> "Создать"
            MobileStringKey.NameRename -> "Переименовать"
            MobileStringKey.NameSave -> "Сохранить название"
            MobileStringKey.NameKeep -> "Оставить как есть"
            MobileStringKey.NameDelete -> "Удалить"
            MobileStringKey.NameDeleteConfirm -> "Удалить сейчас"
            MobileStringKey.NameInvalid -> "Название пустое или слишком длинное."
            MobileStringKey.NameTaken -> "Такое название уже есть."
            MobileStringKey.ChangeFailed -> "Изменение не сохранено."
            MobileStringKey.ChangeOutcomeUnknown ->
                "Неизвестно, сохранено ли изменение. Обновите экран, прежде чем повторять."
        }
}
