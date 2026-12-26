package io.github.utshabasak.bookstorebd.core.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.utshabasak.bookstorebd.core.common.AppBuildInfo
import io.github.utshabasak.bookstorebd.core.common.BookStoreDispatchers
import io.github.utshabasak.bookstorebd.core.common.Dispatcher
import io.github.utshabasak.bookstorebd.core.data.update.ApkCheck
import io.github.utshabasak.bookstorebd.core.datastore.SettingsStore
import io.github.utshabasak.bookstorebd.core.model.AppError
import io.github.utshabasak.bookstorebd.core.model.AppRelease
import io.github.utshabasak.bookstorebd.core.model.Outcome
import io.github.utshabasak.bookstorebd.core.network.BaseClientCall
import io.github.utshabasak.bookstorebd.core.network.NetworkConfig
import io.github.utshabasak.bookstorebd.core.network.ReleaseFeed
import io.github.utshabasak.bookstorebd.core.network.UpdateGate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** Hands a downloaded, verified APK to Android's installer. Only the GitHub build can. */
interface ApkInstaller {
    val canInstall: Boolean

    /** Starts installing; Android asks the person to confirm. */
    suspend fun install(apk: File)
}

/**
 * The update check, for the APK published on GitHub Releases. Two sources are
 * asked together and the newer answer wins: the server's configuration
 * (GET /api/v1/app/config, which asks GitHub on the app's behalf) and the
 * release feed on GitHub itself ([ReleaseFeed]), so one being unavailable
 * never hides an update.
 *
 * The GitHub build is always kept on the newest release: once a newer one is
 * known, the app asks to be updated before anything else.
 */
@Singleton
class UpdateRepository
    @Inject
    constructor(
        private val configRepository: ConfigRepository,
        private val settings: SettingsStore,
        private val gate: UpdateGate,
        private val download: BaseClientCall,
        private val feed: ReleaseFeed,
        private val build: AppBuildInfo,
        private val apks: ApkCheck,
        config: NetworkConfig,
        @ApplicationContext private val context: Context,
        @Dispatcher(BookStoreDispatchers.IO) private val io: CoroutineDispatcher,
    ) {
        private val currentVersion = config.versionCode
        private val feedRelease = MutableStateFlow<AppRelease?>(null)

        /**
         * The newest release either source knows of, when it is newer than this build. One whose APK is
         * anywhere but among this repository's releases is not a release, whoever announced it.
         */
        val newerRelease: Flow<AppRelease?> =
            combine(configRepository.config, feedRelease) { config, fromFeed ->
                listOfNotNull(config?.latestRelease, fromFeed)
                    .filter(::isPublishedHere)
                    .maxByOrNull { it.versionCode }
                    ?.takeIf { it.versionCode > currentVersion }
            }.distinctUntilChanged()

        /**
         * True when this build may no longer be used: the API refuses it, or
         * (in the GitHub build) a newer release is out, even if this phone
         * only learnt of it before going offline.
         */
        val updateRequired: Flow<Boolean> =
            combine(gate.updateRequired, configRepository.config, settings.newestVersionSeen, newerRelease) {
                refused,
                config,
                seen,
                newer,
                ->
                refused ||
                    (config != null && config.minVersionCode > currentVersion) ||
                    (build.selfUpdate && (newer != null || seen > currentVersion))
            }.distinctUntilChanged()

        /**
         * Asks both sources now. Succeeds when either answers; fails only when
         * neither can be reached, so "you have the latest version" is never
         * said without an answer behind it.
         */
        suspend fun check(): Outcome<AppRelease?> =
            coroutineScope {
                val server = async { configRepository.refresh() }
                val fromFeed = async(io) { readFeed() }
                val serverResult = server.await()
                val feedResult = fromFeed.await()
                if (feedResult is Outcome.Success) feedRelease.value = feedResult.value
                if (serverResult is Outcome.Failure && feedResult is Outcome.Failure) {
                    return@coroutineScope serverResult
                }
                val newer = newerRelease.first()
                when {
                    newer != null -> settings.sawVersion(newer.versionCode)

                    // GitHub itself says there is nothing newer: a release seen before was withdrawn, and
                    // there is no update to ask for. Without this the app would stay locked for good.
                    feedResult is Outcome.Success -> settings.forgetVersionSeen()
                }
                Outcome.Success(newer)
            }

        // Parsed first, so "/download/../../../other/repo" is compared as the address it really is.
        private fun isPublishedHere(release: AppRelease): Boolean =
            release.apkUrl
                .toHttpUrlOrNull()
                ?.toString()
                .orEmpty()
                .startsWith(build.downloadsUrl)

        private fun readFeed(): Outcome<AppRelease?> =
            try {
                Outcome.Success(feed.latest())
            } catch (_: IOException) {
                Outcome.Failure(AppError.Offline)
            }

        /**
         * Downloads the APK and checks it against the SHA-256 the release
         * published, then that it is a newer build of this app signed with the
         * same key ([ApkCheck]), which Android checks once more as it installs.
         */
        suspend fun download(
            release: AppRelease,
            onProgress: (Float) -> Unit,
        ): Outcome<File> =
            withContext(io) {
                val folder = File(context.cacheDir, "updates").apply { mkdirs() }
                folder.listFiles()?.forEach { it.delete() }
                // Named by its number: a version's name comes from the feed, and a file's name must not.
                val target = File(folder, "BookStoreBD-${release.versionCode}.apk")
                try {
                    val sha256 = fetch(release, target, onProgress)
                    val problem =
                        when {
                            !sha256.equals(release.sha256, ignoreCase = true) -> "checksum-mismatch"
                            !apks.isUpdateOfThisApp(target) -> "not-an-update"
                            else -> null
                        }
                    if (problem == null) {
                        Outcome.Success(target)
                    } else {
                        target.delete()
                        Outcome.Failure(AppError.Rejected(status = 0, message = null, code = problem))
                    }
                } catch (_: IOException) {
                    target.delete()
                    Outcome.Failure(AppError.Offline)
                }
            }

        /** Writes the release's APK to [target] and returns its SHA-256. */
        private fun fetch(
            release: AppRelease,
            target: File,
            onProgress: (Float) -> Unit,
        ): String {
            val largest = release.apkSize.takeIf { it > 0 } ?: MAX_APK_BYTES
            val digest = MessageDigest.getInstance("SHA-256")
            download.stream(release.apkUrl) { input, length ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        // More than the release's own size is not the release: stop before it fills the phone.
                        if (copied + read > largest) throw IOException("The download is larger than the release")
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        copied += read
                        val total = if (length > 0) length else release.apkSize
                        if (total > 0) onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private companion object {
            const val BUFFER_BYTES = 64 * 1024

            /** For a release that does not say its size; the app is a few megabytes. */
            const val MAX_APK_BYTES = 100L * 1024 * 1024
        }
    }
