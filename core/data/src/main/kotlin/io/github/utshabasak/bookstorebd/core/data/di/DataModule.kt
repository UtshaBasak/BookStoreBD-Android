package io.github.utshabasak.bookstorebd.core.data.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.utshabasak.bookstorebd.core.data.session.SessionManager
import io.github.utshabasak.bookstorebd.core.data.session.SignOutCleanUp
import io.github.utshabasak.bookstorebd.core.data.session.UserSession
import io.github.utshabasak.bookstorebd.core.data.util.AppRequestLanguage
import io.github.utshabasak.bookstorebd.core.data.util.ConnectivityNetworkMonitor
import io.github.utshabasak.bookstorebd.core.data.util.NetworkMonitor
import io.github.utshabasak.bookstorebd.core.data.util.RequestLanguage
import io.github.utshabasak.bookstorebd.core.network.AccessTokenProvider
import io.github.utshabasak.bookstorebd.core.network.SessionRefresher
import io.github.utshabasak.bookstorebd.core.network.di.BaseClient
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
interface DataModule {
    @Binds
    fun bindsAccessTokenProvider(session: SessionManager): AccessTokenProvider

    @Binds
    fun bindsSessionRefresher(session: SessionManager): SessionRefresher

    @Binds
    fun bindsUserSession(session: SessionManager): UserSession

    @Binds
    fun bindsNetworkMonitor(monitor: ConnectivityNetworkMonitor): NetworkMonitor

    @Binds
    fun bindsRequestLanguage(language: AppRequestLanguage): RequestLanguage

    companion object {
        /** The HTTP cache: signed-in answers are not kept there now, but versions before 0.11.0 kept them. */
        @Provides
        @IntoSet
        fun providesHttpCacheCleanUp(
            @BaseClient client: OkHttpClient,
        ): SignOutCleanUp = SignOutCleanUp { client.cache?.evictAll() }
    }
}
