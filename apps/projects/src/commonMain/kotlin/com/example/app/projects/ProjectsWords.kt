package com.example.app.projects

import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang

/**
 * The words this app needs that the shared tables do not have: the filter row, the task table's
 * column titles, the tags field and the explanations of the empty states. Kept here rather than in
 * the shared tables while several modules are being ported at once.
 */
internal interface ProjectsWords {
    val filterAll: String
    val filterReset: String
    val nothingMatches: String
    val nothingMatchesHint: String
    val projectsEmptyHint: String
    val tasksEmptyHint: String
    val columnTask: String
    val columnStatus: String
    val columnTags: String
    val columnCreated: String
    val tagsLabel: String
    val tagsPlaceholder: String
    val tagsHint: String
    val newTaskHint: String

    /** The task exists, some of its files did not go up: a second press only retries the files. */
    val createdUploadFailed: String
}

private object ProjectsWordsRu : ProjectsWords {
    override val filterAll = "Все"
    override val filterReset = "Сбросить"
    override val nothingMatches = "Ничего не подходит"
    override val nothingMatchesHint = "Под выбранный фильтр не попала ни одна задача."
    override val projectsEmptyHint = "Проект появится здесь, когда вас добавят в него в панели Agentiz."
    override val tasksEmptyHint = "Опишите, что нужно сделать, — запуск пайплайна будет отдельным шагом на странице задачи."
    override val columnTask = "Задача"
    override val columnStatus = "Статус"
    override val columnTags = "Теги"
    override val columnCreated = "Создана"
    override val tagsLabel = "Теги"
    override val tagsPlaceholder = "bug, ui"
    override val tagsHint = "Через запятую, необязательно"
    override val newTaskHint = "Задача не запускается сама: пайплайн запускается на её странице."
    override val createdUploadFailed = "Задача создана, но не все файлы загрузились. Нажмите ещё раз, чтобы догрузить остальные."
}

private object ProjectsWordsEn : ProjectsWords {
    override val filterAll = "All"
    override val filterReset = "Reset"
    override val nothingMatches = "Nothing matches"
    override val nothingMatchesHint = "No task matches the selected filter."
    override val projectsEmptyHint = "A project shows up here once you are added to it in the Agentiz panel."
    override val tasksEmptyHint = "Describe what needs doing — running a pipeline is a separate step on the task's page."
    override val columnTask = "Task"
    override val columnStatus = "Status"
    override val columnTags = "Tags"
    override val columnCreated = "Created"
    override val tagsLabel = "Tags"
    override val tagsPlaceholder = "bug, ui"
    override val tagsHint = "Comma-separated, optional"
    override val newTaskHint = "A task does not run by itself: the pipeline is started on its page."
    override val createdUploadFailed = "The task was created, but not every file went up. Press again to upload the rest."
}

private object ProjectsWordsEs : ProjectsWords {
    override val filterAll = "Todas"
    override val filterReset = "Restablecer"
    override val nothingMatches = "Nada coincide"
    override val nothingMatchesHint = "Ninguna tarea coincide con el filtro elegido."
    override val projectsEmptyHint = "Un proyecto aparece aquí cuando te añaden a él en el panel de Agentiz."
    override val tasksEmptyHint = "Describe lo que hay que hacer: ejecutar un pipeline es un paso aparte en la página de la tarea."
    override val columnTask = "Tarea"
    override val columnStatus = "Estado"
    override val columnTags = "Etiquetas"
    override val columnCreated = "Creada"
    override val tagsLabel = "Etiquetas"
    override val tagsPlaceholder = "bug, ui"
    override val tagsHint = "Separadas por comas, opcional"
    override val newTaskHint = "Una tarea no se ejecuta sola: el pipeline se inicia en su página."
    override val createdUploadFailed = "La tarea se creó, pero no se subieron todos los archivos. Pulsa de nuevo para subir el resto."
}

internal fun projectsWords(): ProjectsWords = when (AppLocale.lang) {
    Lang.Ru -> ProjectsWordsRu
    Lang.En -> ProjectsWordsEn
    Lang.Es -> ProjectsWordsEs
}
