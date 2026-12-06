package com.example.app.inbox

import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang

/**
 * The few words the inbox needs and the shared tables do not have: the short section name a tab
 * bar can hold, and the titles of the two empty states. Kept here rather than added to the shared
 * tables while several modules are being ported at once.
 */
internal interface InboxWords {
    val sectionActionable: String
    val emptyTitle: String
    val dismissedEmptyTitle: String
    val dismissedEmptyText: String
    val feedEmptyTitle: String
}

private object InboxWordsRu : InboxWords {
    override val sectionActionable = "Ждёт вас"
    override val emptyTitle = "Всё разобрано"
    override val dismissedEmptyTitle = "Скрытых нет"
    override val dismissedEmptyText = "Ни открытых, ни скрытых строк — разбирать нечего."
    override val feedEmptyTitle = "Лента пуста"
}

private object InboxWordsEn : InboxWords {
    override val sectionActionable = "Needs you"
    override val emptyTitle = "All clear"
    override val dismissedEmptyTitle = "Nothing hidden"
    override val dismissedEmptyText = "No open rows and no hidden ones — nothing to go through."
    override val feedEmptyTitle = "No activity yet"
}

private object InboxWordsEs : InboxWords {
    override val sectionActionable = "Te esperan"
    override val emptyTitle = "Todo al día"
    override val dismissedEmptyTitle = "Nada oculto"
    override val dismissedEmptyText = "No hay filas abiertas ni ocultas: no queda nada por revisar."
    override val feedEmptyTitle = "Sin actividad"
}

internal fun inboxWords(): InboxWords = when (AppLocale.lang) {
    Lang.Ru -> InboxWordsRu
    Lang.En -> InboxWordsEn
    Lang.Es -> InboxWordsEs
}
