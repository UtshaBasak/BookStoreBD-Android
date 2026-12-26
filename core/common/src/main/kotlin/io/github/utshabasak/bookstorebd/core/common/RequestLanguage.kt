package io.github.utshabasak.bookstorebd.core.common

/** The language the app is showing, as the server names it: `bn` or `en`. */
fun interface RequestLanguage {
    fun tag(): String
}
