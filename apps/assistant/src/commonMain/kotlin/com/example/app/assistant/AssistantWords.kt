package com.example.app.assistant

/**
 * The words of the assistant that are not the panel's (those come with its status: title, hint, placeholder).
 *
 * A table of its own rather than entries of the shared strings: nothing outside this app says any of it. The
 * language is the host's (`runtime.locale.langTag`); anything but Russian and Spanish reads English.
 */
internal class AssistantWords(lang: String) {
    private val pick = when {
        lang.startsWith("ru") -> 0
        lang.startsWith("es") -> 2
        else -> 1
    }
    private fun t(ru: String, en: String, es: String) = when (pick) { 0 -> ru; 2 -> es; else -> en }

    val title = t("Ассистент", "Assistant", "Asistente")
    val conversations = t("Диалоги", "Conversations", "Conversaciones")
    val newConversation = t("Новый диалог", "New conversation", "Nueva conversación")
    val untitled = t("Без названия", "Untitled", "Sin título")
    val active = t("Текущий", "Current", "Actual")
    val delete = t("Удалить", "Delete", "Eliminar")
    val send = t("Отправить", "Send", "Enviar")
    val stop = t("Стоп", "Stop", "Detener")
    val placeholder = t("Спросите ассистента…", "Ask the assistant…", "Pregunte al asistente…")
    val welcome = t("Чем помочь?", "How can I help?", "¿En qué puedo ayudar?")
    val thinking = t("Думает…", "Thinking…", "Pensando…")
    val reasoning = t("Размышления", "Reasoning", "Razonamiento")
    val tool = t("Инструмент", "Tool", "Herramienta")
    val running = t("выполняется", "running", "en curso")
    val failed = t("ошибка", "failed", "error")
    val input = t("Параметры", "Input", "Parámetros")
    val output = t("Результат", "Result", "Resultado")
    val retry = t("Повторить", "Retry", "Reintentar")
    val close = t("Закрыть", "Close", "Cerrar")
    val loading = t("Загрузка…", "Loading…", "Cargando…")
    val notConnected = t("Ассистент не подключён", "The assistant is not connected", "El asistente no está conectado")
    val noConversations = t("Диалогов пока нет", "No conversations yet", "Aún no hay conversaciones")
    val history = t("История разговоров", "Conversation history", "Historial de conversaciones")
    val conversationsOverline = t("ДИАЛОГИ", "CONVERSATIONS", "CONVERSACIONES")
    val disclaimer = t(
        "Ассистент может ошибаться. Действия он только готовит — включаете вы.",
        "The assistant can be wrong. It only prepares actions — you turn them on.",
        "El asistente puede equivocarse. Solo prepara las acciones: las activa usted.",
    )
    val failedTitle = t("Не получилось", "Something went wrong", "Algo salió mal")
    val notConnectedHint = t(
        "Проверьте связь с сервером и попробуйте ещё раз",
        "Check the connection to the server and try again",
        "Compruebe la conexión con el servidor e inténtelo de nuevo",
    )
    val noConversationsHint = t("Начните новый — он появится здесь", "Start a new one — it will show here", "Empiece una nueva: aparecerá aquí")
    val done = t("готово", "done", "listo")
    fun tokens(n: Long) = t("токенов: $n", "tokens: $n", "tokens: $n")

    /** The mobile token is gone (401 of the session call): the host is already showing its sign-in screen. */
    val signedOut = t("Сессия истекла — войдите заново", "The session has expired — sign in again", "La sesión ha caducado: inicie sesión de nuevo")
    /** 403 of the session call: the account has no `ai-assistant-<model>` right in the panel. */
    val notAvailable = t(
        "Ассистент недоступен для этой учётной записи. Доступ выдаёт администратор панели.",
        "The assistant is not available to this account. The panel's administrator grants access.",
        "El asistente no está disponible para esta cuenta. El acceso lo concede el administrador del panel.",
    )
    /** 404 of the session call: a server that predates the native chat. */
    val serverTooOld = t(
        "Сервер старше этого приложения: ассистенту нужно обновление сервера.",
        "The server is older than this app: the assistant needs a server update.",
        "El servidor es más antiguo que esta aplicación: el asistente necesita una actualización del servidor.",
    )
}
