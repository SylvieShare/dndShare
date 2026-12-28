package ru.dndshare.preview.characters

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import ru.dndshare.preview.*
import ru.sylvieshare.ui.*

internal data class SheetExit(val route:String,val title:String)

internal fun Navigation.sheetExit(signedIn:Boolean,revoked:Boolean=false):SheetExit {
    val home=if (signedIn) "/chars" else "/handbook"
    val room=linkArgument(current,"session")?.takeIf { signedIn }
    if (room!=null && revoked) return SheetExit("/sessions","К сессиям")
    val previous=history().dropLast(1).lastOrNull()
    val destination=when {
        room!=null && previous?.pageKey=="/sessions/$room" -> previous
        room!=null -> "/sessions/$room"
        previous==null || previous=="/" || !signedIn && privateRoute(previous) -> home
        else -> previous
    }
    val title=when {
        destination=="/chars" -> "К персонажам"
        destination=="/handbook" -> "К справочнику"
        destination=="/sessions" -> "К сессиям"
        destination.startsWith("/sessions/") -> "К сессии"
        destination.startsWith("/chars/new") -> "К созданию"
        else -> "Назад"
    }
    return SheetExit(destination,title)
}

/** Keep retry local to the projection. Reloading the character here can replace a pending draft. */
@Composable
internal fun calculationFailed(request:Request<*>):Boolean {
    if (request.failure==null && !(request.loading && request.revision>0)) return false
    val nav=LocalNav.current
    val exit=nav.sheetExit(LocalSpace.current.user!=null)
    Page {
        PageNotice("Не удалось рассчитать показатели",request.failure ?: "Повторяем расчёт…",
            "Повторить расчёт",request::retry,enabled=!request.loading) {
            ShareTextButton({ nav.replace(exit.route) }) { Text(exit.title) }
        }
    }
    return true
}

@Composable
internal fun SheetFallback(request:Request<*>,revoked:Boolean=false) {
    val nav=LocalNav.current
    val signedIn=LocalSpace.current.user!=null
    val exit=nav.sheetExit(signedIn,revoked)
    val status=request.failureStatus
    val denied=revoked || status==401 || status==403
    val title=when {
        denied -> "Доступ к листу закрыт"
        status==404 -> "Персонаж не найден"
        status==0 -> "Нет связи с сервером"
        else -> "Не удалось открыть лист"
    }
    val detail=when {
        revoked -> "Участник покинул сессию или изменились ваши права."
        denied && !signedIn -> "Войдите в аккаунт, которому доступен этот персонаж."
        denied -> "Проверьте аккаунт или попросите владельца открыть доступ к листу."
        status==404 -> "Проверьте ссылку. Возможно, персонаж удалён или владелец закрыл доступ."
        status==0 -> "На устройстве нет сохранённой копии. Попробуйте снова, когда появится связь."
        else -> request.failure ?: "Попробуйте ещё раз."
    }
    Page {
        if (denied && !signedIn) {
            PageNotice(title,detail,"Войти",{ nav.login() }) {
                ShareTextButton({ nav.replace(exit.route) }) { Text(exit.title) }
            }
        } else {
            PageNotice(title,detail,exit.title,{ nav.replace(exit.route) }) {
                if (!revoked) ShareTextButton(request::retry,enabled=!request.loading) { Text("Повторить") }
            }
        }
    }
}
