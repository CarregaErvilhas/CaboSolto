package com.ocarroeletrico.core

private const val RELEASES = "https://github.com/CarregaErvilhas/CaboSolto/releases"

/** Answers with a redirect to the page of the newest release, whose address has its version. */
const val LATEST_URL = "$RELEASES/latest"

/** The newest APK: a redirect on our own domain, so that Cloudflare counts the downloads, to the file in the release. */
const val APK_URL = "https://download.ocarroeletrico.com/cabosolto.apk"

/** The app's version in the address of a release: null for the engine's releases, or anything else. */
fun appVersionIn(releaseUrl: String): String? = Regex("/releases/tag/android-v(\\d{1,3}\\.\\d{1,2}\\.\\d{1,2})$").find(releaseUrl)?.groupValues?.get(1)

/** Whether [version] is newer than [current]. Both are X.Y.Z; anything after a "-" doesn't count. */
fun isNewer(version: String, current: String): Boolean {
    fun parts(v: String) = v.substringBefore('-').split(".").map { it.toInt() }
    return parts(version).zip(parts(current)).firstOrNull { (a, b) -> a != b }?.let { (a, b) -> a > b } ?: false
}
