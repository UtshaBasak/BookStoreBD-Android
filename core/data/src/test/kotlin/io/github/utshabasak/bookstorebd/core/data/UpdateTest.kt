package io.github.utshabasak.bookstorebd.core.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.utshabasak.bookstorebd.core.common.AppBuildInfo
import io.github.utshabasak.bookstorebd.core.data.repository.ConfigRepository
import io.github.utshabasak.bookstorebd.core.data.repository.UpdateRepository
import io.github.utshabasak.bookstorebd.core.data.update.ApkCheck
import io.github.utshabasak.bookstorebd.core.model.AppError
import io.github.utshabasak.bookstorebd.core.model.AppRelease
import io.github.utshabasak.bookstorebd.core.model.Outcome
import io.github.utshabasak.bookstorebd.core.network.BaseClientCall
import io.github.utshabasak.bookstorebd.core.network.ReleaseFeed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Request
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class UpdateTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.close()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sha = "a".repeat(64)

    private fun release(
        name: String,
        code: Int,
    ) = """{"versionName":"$name","versionCode":$code,"apkSize":10,"sha256":"$sha",""" +
        """"apkUrl":"https://github.com/x/releases/download/v$name/$name.apk"}"""

    private fun config(latest: String?) =
        """{"android":{"minVersionCode":0,"latest":${latest ?: "null"}},"auth":{},""" +
            """"shop":{"delivery":{"insideDhaka":70,"outsideDhaka":120}},"links":{}}"""

    /** Answers the server's configuration and the GitHub feed with [configCode]/[configBody] and [feedCode]/[feedBody]. */
    private fun answer(
        configCode: Int,
        configBody: String,
        feedCode: Int,
        feedBody: String,
    ) {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.url.encodedPath == "/update.json") {
                        MockResponse.Builder().code(feedCode).body(feedBody).build()
                    } else {
                        MockResponse.Builder().code(configCode).body(configBody).build()
                    }
            }
    }

    private fun repository(
        graph: TestGraph,
        selfUpdate: Boolean = true,
        downloadsUrl: String = "https://github.com/x/releases/download/",
    ): UpdateRepository {
        val config = graph.config.copy(releaseFeedUrl = server.url("/update.json").toString())
        return UpdateRepository(
            configRepository = ConfigRepository(graph.api, graph.cache, graph.mappers, graph.json),
            settings = graph.settings,
            gate = graph.gate,
            download = BaseClientCall(graph.base),
            feed = ReleaseFeed(graph.base, graph.json, config),
            build = AppBuildInfo("0.1.0", config.versionCode, selfUpdate, "https://github.com/x/releases", downloadsUrl = downloadsUrl),
            apks = ApkCheck(context),
            config = config,
            context = context,
            io = UnconfinedTestDispatcher(),
        )
    }

    @Test
    fun `a newer release on GitHub is found even when the server does not know of it`() =
        runTest {
            answer(200, config(latest = null), 200, release("0.2.0", 200))
            val updates = repository(TestGraph(server))

            val found = updates.check()

            assertThat((found as Outcome.Success).value?.versionName).isEqualTo("0.2.0")
            assertThat(updates.updateRequired.first()).isTrue()
        }

    @Test
    fun `the newer of the two answers wins`() =
        runTest {
            answer(200, config(release("0.3.0", 300)), 200, release("0.2.0", 200))
            val updates = repository(TestGraph(server))

            assertThat((updates.check() as Outcome.Success).value?.versionCode).isEqualTo(300)
        }

    @Test
    fun `this build being the newest is not an update`() =
        runTest {
            answer(200, config(latest = null), 200, release("0.1.0", 100))
            val updates = repository(TestGraph(server))

            assertThat((updates.check() as Outcome.Success).value).isNull()
            assertThat(updates.updateRequired.first()).isFalse()
        }

    @Test
    fun `the server being down is not reported as up to date`() =
        runTest {
            answer(503, "{}", 503, "")
            val updates = repository(TestGraph(server))

            assertThat(updates.check()).isInstanceOf(Outcome.Failure::class.java)
        }

    @Test
    fun `either source answering is enough`() =
        runTest {
            answer(503, "{}", 200, release("0.2.0", 200))
            val updates = repository(TestGraph(server))

            assertThat((updates.check() as Outcome.Success).value?.versionCode).isEqualTo(200)
        }

    @Test
    fun `a release without a feed yet is no update, and a feed without a checksum is ignored`() =
        runTest {
            answer(200, config(latest = null), 404, "Not Found")
            assertThat((repository(TestGraph(server)).check() as Outcome.Success).value).isNull()

            answer(200, config(latest = null), 200, release("0.2.0", 200).replace(sha, "not-a-checksum"))
            assertThat((repository(TestGraph(server)).check() as Outcome.Success).value).isNull()
        }

    @Test
    fun `a phone that saw a newer release stays locked while offline`() =
        runTest {
            val graph = TestGraph(server)
            graph.settings.sawVersion(200)
            answer(503, "{}", 503, "")

            assertThat(repository(graph).updateRequired.first()).isTrue()
        }

    @Test
    fun `a withdrawn release does not leave the app locked`() =
        runTest {
            val graph = TestGraph(server)
            graph.settings.sawVersion(900)
            answer(200, config(latest = null), 200, release("0.1.0", 100))
            val updates = repository(graph)

            updates.check()

            assertThat(updates.updateRequired.first()).isFalse()
        }

    @Test
    fun `the server alone cannot say a release was withdrawn`() =
        runTest {
            val graph = TestGraph(server)
            graph.settings.sawVersion(200)
            answer(200, config(latest = null), 503, "")
            val updates = repository(graph)

            updates.check()

            assertThat(updates.updateRequired.first()).isTrue()
        }

    @Test
    fun `an APK from outside this repository's releases is not an update`() =
        runTest {
            listOf(
                "https://apk.example/BookStoreBD.apk",
                "https://github.com/other/releases/download/v0.9.0/BookStoreBD.apk",
                "https://github.com/x/releases/download/../../../other/releases/download/v0.9.0/BookStoreBD.apk",
                "http://github.com/x/releases/download/v0.9.0/BookStoreBD.apk",
            ).forEach { address ->
                answer(
                    200,
                    config(release("0.9.0", 900).replace("https://github.com/x/releases/download/v0.9.0/0.9.0.apk", address)),
                    404,
                    "",
                )
                val updates = repository(TestGraph(server))

                assertThat((updates.check() as Outcome.Success).value).isNull()
                assertThat(updates.updateRequired.first()).isFalse()
            }
        }

    @Test
    fun `a download that goes past the release's size is stopped`() =
        runTest {
            val updates = repository(TestGraph(server), downloadsUrl = "")
            val served = "x".repeat(4096)
            server.enqueue(MockResponse.Builder().body(served).build())
            val sha256 = MessageDigest.getInstance("SHA-256").digest(served.toByteArray()).joinToString("") { "%02x".format(it) }

            val result = updates.download(AppRelease("0.9.0", 900, server.url("/a.apk").toString(), 100, sha256, "", "")) { }

            assertThat(result).isInstanceOf(Outcome.Failure::class.java)
        }

    private fun packageInfo(
        name: String,
        code: Long,
        certificate: String,
    ) = PackageInfo().apply {
        packageName = name
        longVersionCode = code
        signingInfo = SigningInfo()
        shadowOf(signingInfo).setSignatures(arrayOf(Signature(certificate.toByteArray())))
        shadowOf(signingInfo).setPastSigningCertificates(arrayOf(Signature(certificate.toByteArray())))
    }

    /** Downloads version 900, whose APK Android reads as [offered], onto a phone with version 100 of this app. */
    private suspend fun download(offered: PackageInfo?): Outcome<File> {
        val packages = shadowOf(context.packageManager)
        packages.installPackage(packageInfo(context.packageName, 100, "our key"))
        val target = File(context.cacheDir, "updates/BookStoreBD-900.apk")
        offered?.let { packages.setPackageArchiveInfo(target.path, it) }
        val served = "an APK"
        server.enqueue(MockResponse.Builder().body(served).build())
        val sha256 = MessageDigest.getInstance("SHA-256").digest(served.toByteArray()).joinToString("") { "%02x".format(it) }
        val release = AppRelease("0.9.0", 900, server.url("/a.apk").toString(), served.length.toLong(), sha256, "", "")
        return repository(TestGraph(server), downloadsUrl = "").download(release) { }.also {
            if (it is Outcome.Failure) assertThat(target.exists()).isFalse()
        }
    }

    @Test
    fun `a newer build of this app with the same certificate is ready to install`() =
        runTest {
            assertThat(download(packageInfo(context.packageName, 900, "our key"))).isInstanceOf(Outcome.Success::class.java)
        }

    @Test
    fun `an APK with the right checksum but the wrong contents is thrown away`() =
        runTest {
            val wrong =
                mapOf(
                    "older version" to packageInfo(context.packageName, 99, "our key"),
                    "same version" to packageInfo(context.packageName, 100, "our key"),
                    "another app" to packageInfo("com.example.other", 900, "our key"),
                    "another signer" to packageInfo(context.packageName, 900, "someone else's key"),
                    "not an APK" to null,
                )
            wrong.forEach { (what, offered) ->
                val result = download(offered)
                assertWithMessage(what).that((result as? Outcome.Failure)?.error).isEqualTo(AppError.Rejected(0, null, "not-an-update"))
            }
        }

    @Test
    fun `only the shop's server can say this version is too old`() =
        runTest {
            val graph = TestGraph(server)
            val elsewhere = MockWebServer().apply { start() }
            elsewhere.enqueue(MockResponse.Builder().code(426).body("").build())

            graph.base
                .newCall(Request.Builder().url(elsewhere.url("/cover.jpg")).build())
                .execute()
                .close()
            assertThat(graph.gate.updateRequired.value).isFalse()

            server.enqueue(MockResponse.Builder().code(426).body("{}").build())
            val _ = runCatching { graph.api.appConfig() }
            assertThat(graph.gate.updateRequired.value).isTrue()
            elsewhere.close()
        }

    @Test
    fun `the Play build is never locked by a newer GitHub release`() =
        runTest {
            answer(200, config(release("0.2.0", 200)), 200, release("0.2.0", 200))
            val updates = repository(TestGraph(server), selfUpdate = false)

            updates.check()

            assertThat(updates.updateRequired.first()).isFalse()
        }
}
