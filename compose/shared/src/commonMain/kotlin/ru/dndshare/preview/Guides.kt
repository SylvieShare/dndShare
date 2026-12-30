package ru.dndshare.preview

import androidx.compose.runtime.*
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import ru.dndshare.data.*
import ru.sylvieshare.ui.*

internal data class GuidePage(val title: String, val body: String, val target: String? = null, val tab: String? = null)

/** An automatic tour has one opportunity per page visit. A window resize
 * changes the tutorial profile but must not interrupt an editor already in use. */
internal class GuideVisit {
    private var requested=false
    private var edited=false

    fun begin():Boolean {
        if (requested || edited) return false
        requested=true
        return true
    }

    fun editorOpened() { edited=true }
    fun mayPresent()=requested && !edited
}

internal val LocalGuideVisit=staticCompositionLocalOf<GuideVisit?> { null }

internal val LocalGuideTargets = staticCompositionLocalOf<ShareGuideTargets> { error("Нет области обучения") }

/** Reveal just the intended control, even on a horizontally scrolled rail. */
internal fun Modifier.guideControl(id: String, active: String?): Modifier = composed {
    val reveal = remember { BringIntoViewRequester() }
    if (id == active) LaunchedEffect(id) {
        withFrameNanos { }
        reveal.bringIntoView()
    }
    this.bringIntoViewRequester(reveal).shareGuideAnchor(id)
}

internal class GuideSession(val profile: GuideResult?,val pages: List<GuidePage>) {
    var position by mutableIntStateOf(-1)
    val page get() = pages.getOrNull(position)
    val previewTab get() = pages.take(position+1).lastOrNull { it.tab != null }?.tab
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
    val visit = LocalGuideVisit.current ?: remember(space) { GuideVisit() }
    val nav = LocalNav.current
    val guide = remember(space,profile,pages) { GuideSession(profile,pages) }
    if (profile == null) return guide
    val save = key(guide) { rememberAction() }
    var previous by remember(guide) { mutableStateOf<String?>(null) }
    var checked by remember(guide) { mutableStateOf(false) }
    var pending by remember(guide) { mutableStateOf<Boolean?>(null) }
    val available by rememberUpdatedState(ready && !LocalOffline.current)
    LaunchedEffect(guide) {
        // A live-session refresh may toggle loading while the profile request is already in flight.
        snapshotFlow { available }.first { it }
        if (!visit.begin()) return@LaunchedEffect
        try {
            val result = space.library.tutorials().firstOrNull(profile::sameProfile)
            if (checked) return@LaunchedEffect
            checked = true
            previous = result?.status
            if (result == null && visit.mayPresent() && !nav.report && !nav.auth && !nav.settings && guide.page == null && !guide.manual) guide.position = 0
        } catch (e: Exception) { e.explanation() }
    }
    val current = guide.page ?: return guide
    val last = guide.position == guide.pages.lastIndex
    fun close() {
        save.error = null
        pending = null
        guide.position = -1
    }
    fun finish(completed: Boolean) {
        if (save.busy) return
        pending = completed
        save.run {
            // A manual replay can finish before the initial GET or after a network error.
            // Never replace an earlier completion with a dismissal from a newer revision.
            if (!checked && !completed) {
                val result = space.library.tutorials().firstOrNull(profile::sameProfile)
                if (!checked) previous = result?.status
                checked = true
            }
            if (completed || previous != "completed") {
                val status = if (completed) "completed" else "dismissed"
                space.library.finish(profile.copy(status = status))
                previous = status
                checked = true
            }
            close()
        }
    }
    ShareGuideOverlay(
        target = targets[current.target], title = current.title, text = current.body,
        progress = "${guide.position+1} из ${guide.pages.size}", previous = "Назад",
        next = if (save.error != null) "Повторить" else if (last) "Завершить" else "Дальше",
        skip = if (save.error == null) "Пропустить" else "Закрыть без сохранения",
        onPrevious = if (guide.position > 0 && save.error == null) ({ guide.position-- }) else null,
        onNext = { if (save.error != null) finish(requireNotNull(pending)) else if (last) finish(true) else guide.position++ },
        onSkip = { if (save.error != null) close() else finish(false) }, busy = save.busy, feedback = save.error,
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

internal fun sessionPages(dm: Boolean, hasCharacter: Boolean, hasChapter: Boolean, phone: Boolean) = buildList {
    fun step(title: String, body: String, anchor: String, tab: String? = null) {
        add(GuidePage(title,body,anchor,tab))
    }
    step(if (dm) "Рабочее место мастера" else "Ваша игровая сессия",
        "В шапке видны название приключения и глава. Стрелка слева вернёт к списку сессий. Обучение можно прервать в любой момент.", "session-heading")
    step(if (phone) "Разделы под рукой" else "Разделы сессии",
        if (phone) "Прокручивайте ряд значков вбок. Подпись показывает открытый раздел. Кнопки инструментов находятся над ним."
        else "Выбирайте раздел по значку и подписи. Если все разделы не помещаются, прокрутите ряд вбок.", "session-tabs")
    if (dm) {
        step("Карта истории", "В «Сюжете» выберите арку, главу и сцену. Откройте блок на схеме или в списке. После перестановки карточек сохраните позиции.", "session-story")
        step("Партия и приглашения", "Здесь доступны код приглашения, статус сессии и состав группы. Участники могут видеть разные сведения в зависимости от настроек.", "session-party")
        step("Сцена и очередь", "Перенесите участников из запаса, проверьте инициативу и начните бой. При равной инициативе порядок можно изменить вручную. «Следующий ход» передаёт ход и ведёт счёт раундов.", "session-combat")
        step("Запасы существ", "Разделите противников по группам. Отсюда их можно переносить на сцену и обратно. Для выбывших участников есть отдельный список.", "session-reserve")
        step("Материалы приключения", "Добавьте изображение, видео или записку. Подготовка материала не включает трансляцию. Перед показом проверьте, что увидят игроки.", "session-materials")
        step("Карта сессии", "Добавьте карту из библиотеки, расставьте жетоны и настройте видимость. Камера мастера и экран игроков настраиваются отдельно.", "session-map")
        step("Мир", "Отмечайте локации и остановки на изображении, прокладывайте маршруты и связывайте их с главами приключения.", "session-world")
        step("Встречи и дневник", "Назначайте встречи и записывайте итоги игры. Проверьте, какие записи доступны группе.", "session-journal")
    } else {
        if (hasChapter) step("Текущая глава", "Здесь появятся название и описание главы, которую выбрал мастер. Страница обновится при смене главы.", "session-chapter","Партия")
        step("Ваша группа", "Здесь видны участники и доступные сведения об их персонажах. Показ здоровья и доступ к чужим листам настраивает мастер.", "session-members","Партия")
        step("Календарь кампании", "Сверьте дату следующей встречи и расписание остальных игр в разделе партии.", "session-meetings","Партия")
        if (hasCharacter) step("Общение и обмен", "Здесь можно написать участнику и проверить предложения обмена. Перед подтверждением сверьте предмет и получателя.", "session-exchange")
        step("Связь с сессией", "Если соединение прервётся, вверху появится предупреждение. При восстановлении связи состав группы и хроника обновятся.", "session-heading")
    }
    step("Хроника игры", "Здесь появляются доступные вам броски, события и результаты действий. Откройте запись, чтобы увидеть подробности.", "session-events")
    if (dm) {
        step("Экран игроков", "Покажите материал или очередь боя. Можно временно затемнить экран. Для звука на экране игрокам нужно нажать «Включить звук».", "session-screen")
        step("Таймеры", "Запустите отсчёт и выберите, увидят ли его игроки. Перетащите окно таймера за заголовок.", "session-timers")
        step("Настройки группы", "Задайте правила обмена, доступ к листам и видимость показателей. Проверьте изменения с точки зрения игрока.", "session-settings")
    }
    step("Броски за столом", "Выберите кость и модификатор. Во время обучения броски, бой, музыка и трансляция не запускаются.", "session-dice")
    step("Можно начинать", "Здесь можно снова открыть подсказки. В аккаунте на вкладке «Обучение» можно включить их автоматический показ для этой роли и устройства.", "session-guide")
}
