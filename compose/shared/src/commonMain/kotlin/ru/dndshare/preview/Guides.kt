package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

internal data class GuidePage(val title: String, val body: String, val target: String? = null, val tab: String? = null)

internal val LocalGuideTargets = staticCompositionLocalOf<ShareGuideTargets> { error("Нет области обучения") }

internal class GuideSession(val profile: GuideResult?,val pages: List<GuidePage>) {
    var position by mutableIntStateOf(-1)
    val page get() = pages.getOrNull(position)
    var manual by mutableStateOf(false)
        private set
    fun start() { manual = true; position = 0 }
}

@Composable
internal fun rememberGuide(
    profile: GuideResult?, pages: List<GuidePage>, ready: Boolean,
): GuideSession {
    val space = LocalSpace.current
    val targets = LocalGuideTargets.current
    val nav = LocalNav.current
    val guide = remember(space,profile,pages) { GuideSession(profile,pages) }
    if (profile == null) return guide
    val save = key(guide) { rememberAction() }
    var previous by remember(guide) { mutableStateOf<String?>(null) }
    val available by rememberUpdatedState(ready && !LocalOffline.current)
    LaunchedEffect(guide) {
        // A live-session refresh may toggle loading while the profile request is already in flight.
        snapshotFlow { available }.first { it }
        try {
            val result = space.library.tutorials().firstOrNull(profile::sameProfile)
            previous = result?.status
            if (result == null && !nav.report && !nav.auth && !nav.settings && guide.page == null && !guide.manual) guide.position = 0
        } catch (e: Exception) { e.explanation() }
    }
    val current = guide.page ?: return guide
    val last = guide.position == guide.pages.lastIndex
    fun finish(completed: Boolean) {
        if (save.busy) return
        if (!completed && (save.error != null || previous == "completed")) {
            save.error = null
            guide.position = -1
            return
        }
        val status = if (completed) "completed" else "dismissed"
        save.run {
            space.library.finish(profile.copy(status = status))
            previous = status
            guide.position = -1
        }
    }
    ShareGuideOverlay(
        target = targets[current.target], title = current.title, text = current.body,
        progress = "${guide.position+1} из ${guide.pages.size}", previous = "Назад",
        next = if (last) "Завершить" else "Дальше",
        skip = if (save.error == null) "Пропустить" else "Закрыть без сохранения",
        onPrevious = if (guide.position > 0) ({ save.error = null; guide.position-- }) else null,
        onNext = { if (last) finish(true) else { save.error = null; guide.position++ } },
        onSkip = { finish(false) }, busy = save.busy, feedback = save.error,
    )
    return guide
}

@Composable
internal fun sessionProfile(view: SessionView): GuideResult {
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val source = view.session.systemId?.takeIf { it > 0 }?.let { "source:$it" } ?: "unassigned"
    return GuideResult(if (view.master) "session-dm" else "session-player",source,
        if (width <= 760f) "mobile" else "desktop","completed",DndGuideRevision)
}

internal fun sessionPages(dm: Boolean) = buildList {
    add(GuidePage(if (dm) "Рабочее место мастера" else "Ваша игровая сессия",
        "Здесь встретится ваша группа. «Сессии» возвращает к списку приключений. Прогулку можно прервать и запустить снова кнопкой информации в шапке.",
        "session-heading"))
    if (dm) {
        add(GuidePage("От главы до сцены",
            "Выберите арку и главу. В списке можно открыть подробности, на схеме — разложить карточки и связать их. После перемещения сохраните позиции.",
            "session-tabs","Сюжет"))
        add(GuidePage("Партия и приглашения",
            "Скопируйте код приглашения и передайте его игрокам. Здесь же можно менять порядок участников и управлять составом группы.",
            "session-tabs","Партия"))
        add(GuidePage("Бой и карты",
            "Во вкладке боя подготовьте участников и инициативу. В «Картах» добавьте копию из библиотеки, расставьте жетоны и настройте видимость. «Мир» хранит изображения с маршрутами и остановками.",
            "session-tabs"))
        add(GuidePage("Экран игроков",
            "Кнопка с глазом открывает настройки показа. Выберите материал или бой и проверьте, что увидят игроки. Для звука на экране нужно нажать «Включить звук».",
            "session-screen"))
        add(GuidePage("Настройки группы",
            "В настройках можно дать игрокам доступ к листам друг друга, настроить обмен и кармические кубики. Все изменения применяет мастер.",
            "session-settings"))
    } else {
        add(GuidePage("Текущая глава и партия",
            "Следите за текущей главой и составом группы. Какие сведения о персонажах доступны, определяет мастер.",
            "session-tabs","Партия"))
        add(GuidePage("Общение и хроника",
            "В «Общении» доступны сообщения и обмен с участниками. Хроника показывает события, доступные вашему персонажу.",
            "session-tabs"))
    }
    add(GuidePage("Броски за столом",
        "Нажмите значок кубиков, чтобы выбрать кость. Во время обучения броски, бой, музыка и трансляция не запускаются.",
        "session-dice"))
    add(GuidePage("Можно начинать",
        "Результат сохранится для вашей роли, системы и размера экрана. Повторно пройти подсказки можно в этой шапке.",
        "session-guide"))
}
