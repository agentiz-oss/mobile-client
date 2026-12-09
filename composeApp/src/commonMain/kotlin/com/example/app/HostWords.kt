package com.example.app

import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang

/**
 * The host's own words: Home, the account menu, the sign-in flow's brand panel. Everything an app
 * says is in `com.example.app.i18n.Strings`; these exist only on the frame around the apps.
 *
 * An interface with one object per language, as the shared table is: a language that is missing an
 * entry does not compile.
 */
internal interface HostWords {
    val overview: String
    val overviewHint: String
    val more: String
    val waitingForYou: String
    val nothingWaiting: String
    val nothingWaitingHint: String
    val allInbox: String
    val projects: String
    val allProjects: String
    val runningNow: String
    val nothingRunning: String
    val nothingRunningHint: String
    val projectOff: String
    val noProjects: String
    val noProjectsHint: String
    val runsInFlight: String
    val runsInFlightHint: String
    val workersNeedAttention: String
    val workersFine: String
    val lightTheme: String
    val darkTheme: String
    val appSettings: String
    val signOutQuestion: String
    fun signOutText(login: String, server: String): String
    val cancel: String
    val account: String
    val version: String
    val brandTitle: String
    val brandLead: String
    val brandQueue: String
    val brandReview: String
    val brandFleet: String
    val notUpdating: String
    /** The iOS offer of a newer TestFlight build. */
    val newBuildTitle: String
    fun newBuildText(build: Int): String
    val openTestFlight: String
    val later: String
    /** Home's widget of the subscriptions pinned from «Воркеры». */
    val subscriptionLimits: String
    val allWorkers: String

    companion object {
        val current: HostWords
            get() = when (AppLocale.lang) {
                Lang.Ru -> Ru
                Lang.En -> En
                Lang.Es -> Es
            }
    }

    object Ru : HostWords {
        override val overview = "Обзор"
        override val overviewHint = "Что ждёт вас и что идёт прямо сейчас"
        override val more = "Ещё"
        override val waitingForYou = "Ждёт вас"
        override val nothingWaiting = "Ничего не ждёт"
        override val nothingWaitingHint = "Вопросы агентов, ревью и неудачные отправки появятся здесь."
        override val allInbox = "Все входящие"
        override val projects = "Проекты"
        override val allProjects = "Все проекты"
        override val runningNow = "Идёт сейчас"
        override val nothingRunning = "Ничего не запущено"
        override val nothingRunningHint = "Запуски этого проекта появятся здесь"
        override val projectOff = "выключен"
        override val noProjects = "Проектов пока нет"
        override val noProjectsHint = "Проекты создаются в панели Agentiz или через MCP."
        override val runsInFlight = "Идёт сейчас"
        override val runsInFlightHint = "запусков в работе"
        override val workersNeedAttention = "Воркеры требуют внимания"
        override val workersFine = "Воркеры в порядке"
        override val lightTheme = "Светлая тема"
        override val darkTheme = "Тёмная тема"
        override val appSettings = "Настройки приложения"
        override val signOutQuestion = "Выйти из аккаунта?"
        override fun signOutText(login: String, server: String) =
            "$login на $server. Это устройство перестанет получать уведомления; войти снова можно логином и паролем панели."
        override val cancel = "Отмена"
        override val account = "Аккаунт"
        override val version = "Версия"
        override val brandTitle = "Команда агентов у вас в кармане"
        override val brandLead = "Задачи, запуски и решения, которые ждут человека, — на телефоне, планшете и компьютере."
        override val brandQueue = "Отвечайте на вопросы агентов, не открывая ноутбук"
        override val brandReview = "Принимайте и отклоняйте изменения с диффом перед глазами"
        override val brandFleet = "Следите за воркерами и лимитами подписок"
        override val notUpdating = "Не обновляется"
        override val newBuildTitle = "Вышла новая версия"
        override fun newBuildText(build: Int) = "В TestFlight есть сборка $build — новее установленной. Откройте TestFlight и нажмите «Обновить»."
        override val openTestFlight = "Открыть TestFlight"
        override val later = "Позже"
        override val subscriptionLimits = "Лимиты подписок"
        override val allWorkers = "Все воркеры"
    }

    object En : HostWords {
        override val overview = "Overview"
        override val overviewHint = "What is waiting for you and what is running right now"
        override val more = "More"
        override val waitingForYou = "Waiting for you"
        override val nothingWaiting = "Nothing is waiting"
        override val nothingWaitingHint = "Agents' questions, reviews and failed pushes will show up here."
        override val allInbox = "The whole inbox"
        override val projects = "Projects"
        override val allProjects = "All projects"
        override val runningNow = "Running now"
        override val nothingRunning = "Nothing is running"
        override val nothingRunningHint = "This project's runs show up here"
        override val projectOff = "off"
        override val noProjects = "No projects yet"
        override val noProjectsHint = "Projects are created in the Agentiz panel or over MCP."
        override val runsInFlight = "Running now"
        override val runsInFlightHint = "runs in flight"
        override val workersNeedAttention = "Workers need attention"
        override val workersFine = "Workers are fine"
        override val lightTheme = "Light theme"
        override val darkTheme = "Dark theme"
        override val appSettings = "App settings"
        override val signOutQuestion = "Sign out?"
        override fun signOutText(login: String, server: String) =
            "$login at $server. This device will stop receiving notifications; sign in again with the panel's login and password."
        override val cancel = "Cancel"
        override val account = "Account"
        override val version = "Version"
        override val brandTitle = "A team of agents in your pocket"
        override val brandLead = "Tasks, runs and the decisions that wait for a person — on a phone, a tablet and a desktop."
        override val brandQueue = "Answer agents' questions without opening a laptop"
        override val brandReview = "Approve and reject changes with the diff in front of you"
        override val brandFleet = "Keep an eye on workers and subscription limits"
        override val notUpdating = "Not updating"
        override val newBuildTitle = "A new version is out"
        override fun newBuildText(build: Int) = "Build $build is on TestFlight — newer than this one. Open TestFlight and tap «Update»."
        override val openTestFlight = "Open TestFlight"
        override val later = "Later"
        override val subscriptionLimits = "Subscription limits"
        override val allWorkers = "All workers"
    }

    object Es : HostWords {
        override val overview = "Resumen"
        override val overviewHint = "Lo que le espera y lo que se está ejecutando ahora"
        override val more = "Más"
        override val waitingForYou = "Le espera"
        override val nothingWaiting = "Nada pendiente"
        override val nothingWaitingHint = "Las preguntas de los agentes, las revisiones y los envíos fallidos aparecerán aquí."
        override val allInbox = "Toda la bandeja"
        override val projects = "Proyectos"
        override val allProjects = "Todos los proyectos"
        override val runningNow = "En curso"
        override val nothingRunning = "Nada en ejecución"
        override val nothingRunningHint = "Las ejecuciones de este proyecto aparecen aquí"
        override val projectOff = "apagado"
        override val noProjects = "Aún no hay proyectos"
        override val noProjectsHint = "Los proyectos se crean en el panel de Agentiz o mediante MCP."
        override val runsInFlight = "En curso"
        override val runsInFlightHint = "ejecuciones en marcha"
        override val workersNeedAttention = "Los workers requieren atención"
        override val workersFine = "Los workers están bien"
        override val lightTheme = "Tema claro"
        override val darkTheme = "Tema oscuro"
        override val appSettings = "Ajustes de la aplicación"
        override val signOutQuestion = "¿Cerrar sesión?"
        override fun signOutText(login: String, server: String) =
            "$login en $server. Este dispositivo dejará de recibir notificaciones; puede volver a entrar con el usuario y la contraseña del panel."
        override val cancel = "Cancelar"
        override val account = "Cuenta"
        override val version = "Versión"
        override val brandTitle = "Un equipo de agentes en su bolsillo"
        override val brandLead = "Tareas, ejecuciones y las decisiones que esperan a una persona — en el teléfono, la tableta y el escritorio."
        override val brandQueue = "Responda a las preguntas de los agentes sin abrir el portátil"
        override val brandReview = "Apruebe y rechace cambios con el diff delante"
        override val brandFleet = "Vigile los workers y los límites de las suscripciones"
        override val notUpdating = "Sin actualizar"
        override val newBuildTitle = "Hay una versión nueva"
        override fun newBuildText(build: Int) = "La compilación $build está en TestFlight, más reciente que esta. Abra TestFlight y pulse «Actualizar»."
        override val openTestFlight = "Abrir TestFlight"
        override val later = "Más tarde"
        override val subscriptionLimits = "Límites de suscripciones"
        override val allWorkers = "Todos los workers"
    }
}

/** Read during composition it follows the language, as `strings` does. */
internal val words: HostWords get() = HostWords.current
