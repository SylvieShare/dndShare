package ru.dndshare.data

/** Match the server's Unicode code point limits. Never truncate a password silently. */
fun String.codePointsCount() = count { !it.isLowSurrogate() }

fun passwordChangeError(current: String, next: String): String? = when {
    current.isEmpty() -> "Введите текущий пароль."
    next.codePointsCount() !in 4..256 -> "Новый пароль должен содержать от 4 до 256 символов."
    current == next -> "Новый пароль должен отличаться от текущего."
    else -> null
}
