package ru.ardcode.boostytv.core.domain

import java.io.IOException

/** What to show instead of an exception's own text, which is English and technical. */
fun Throwable.userMessage(): String =
    if (generateSequence(this) { it.cause }.take(8).any { it is IOException }) {
        "Нет связи с Boosty. Проверьте, что телевизор подключён к интернету."
    } else {
        "Boosty сейчас не отвечает. Попробуйте ещё раз чуть позже."
    }
