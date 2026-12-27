package io.github.utshabasak.bookstorebd.core.data.repository

import io.github.utshabasak.bookstorebd.core.common.RequestLanguage
import io.github.utshabasak.bookstorebd.core.data.inbox.LiveEvent
import io.github.utshabasak.bookstorebd.core.data.inbox.LiveUpdates
import io.github.utshabasak.bookstorebd.core.data.session.UserSession
import io.github.utshabasak.bookstorebd.core.datastore.SettingsStore
import io.github.utshabasak.bookstorebd.core.model.Outcome
import io.github.utshabasak.bookstorebd.core.network.AccountApi
import io.github.utshabasak.bookstorebd.core.network.apiCall
import io.github.utshabasak.bookstorebd.core.network.dto.LanguageDto
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the account's language in step with the app's, so its e-mails and
 * notifications are written in the language the person reads the app in, as on
 * the website. Every request already names the language, and signing in saves
 * it; this is for a switch while signed in.
 */
@Singleton
class AccountLanguage
    @Inject
    constructor(
        private val api: AccountApi,
        private val session: UserSession,
        private val language: RequestLanguage,
        private val settings: SettingsStore,
        private val live: LiveUpdates,
        private val json: Json,
    ) {
        /**
         * Called whenever the app comes up, which it does again after a switch.
         * [chosen] is whether the person picked the language in the app: until
         * then, what they chose on the website is left as it is.
         */
        suspend fun sync(chosen: Boolean) {
            val tag = language.tag()
            val told = settings.languageTold()
            if (tag == told) return
            if ((told == null && !chosen) || session.currentUser() == null) {
                // Nothing to change on an account. A later sign-in names the language itself.
                settings.setLanguageTold(tag)
                return
            }
            if (apiCall(json) { api.setLanguage(LanguageDto(tag)) } is Outcome.Success) settings.setLanguageTold(tag)
            // What came from the shop is in the old language: the lists showing it read it again.
            live.announce(LiveEvent.Changed)
        }
    }
