package io.github.utshabasak.bookstorebd.core.data.session

/** Somewhere outside the session that may hold what an account's requests brought back: emptied when it signs out. */
fun interface SignOutCleanUp {
    fun clean()
}
