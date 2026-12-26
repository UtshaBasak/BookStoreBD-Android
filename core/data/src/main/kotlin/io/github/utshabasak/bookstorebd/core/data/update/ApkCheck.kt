package io.github.utshabasak.bookstorebd.core.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject

/**
 * Reads a downloaded APK before it is handed to Android's installer: it has to
 * be this app, newer than what is installed, and signed with the same
 * certificate. Android checks all of this again as it installs; asking first
 * means a wrong file is thrown away and said to be wrong, and the installer
 * never sees it.
 */
class ApkCheck
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun isUpdateOfThisApp(apk: File): Boolean {
            val packages = context.packageManager
            val offered = packages.getPackageArchiveInfo(apk.path, SIGNERS) ?: return false
            val installed = packages.getPackageInfo(context.packageName, SIGNERS)
            val ours = installed.certificates()
            return offered.packageName == installed.packageName &&
                PackageInfoCompat.getLongVersionCode(offered) > PackageInfoCompat.getLongVersionCode(installed) &&
                ours.isNotEmpty() &&
                offered.certificates().containsAll(ours)
        }

        /** The SHA-256 of each signing certificate, and of those it replaced where the key has been rotated. */
        private fun PackageInfo.certificates(): Set<String> {
            val certificates =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
                } else {
                    @Suppress("DEPRECATION")
                    signatures
                }
            return certificates
                .orEmpty()
                .map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { byte -> "%02x".format(byte) } }
                .toSet()
        }

        private companion object {
            @Suppress("DEPRECATION")
            val SIGNERS =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    PackageManager.GET_SIGNING_CERTIFICATES
                } else {
                    PackageManager.GET_SIGNATURES
                }
        }
    }
