package io.github.utshabasak.bookstorebd.core.common

/** The build, as the app module knows it: shown in About, and deciding whether the app updates itself. */
data class AppBuildInfo(
    val versionName: String,
    val versionCode: Int,
    /** True in the GitHub build, which installs its own updates; false in the Play build. */
    val selfUpdate: Boolean,
    /** Where the APKs are published, for "see all releases". */
    val releasesUrl: String,
    /** Where someone else can get the app, for "Share the app": the newest release, or the Play listing. */
    val shareUrl: String = "",
    /**
     * What every update's address starts with: this repository's own release files. Blank only in a debug
     * build that is testing the updater against a local feed.
     */
    val downloadsUrl: String = "$releasesUrl/download/",
)
