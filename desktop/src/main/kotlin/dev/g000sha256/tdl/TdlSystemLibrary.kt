package dev.g000sha256.tdl

import com.tmplayer.desktop.os.TdlibCopy

/**
 * Stands in for tdl-coroutines' own loader, which copies TDLib (64 MB on Linux) into a new
 * temporary folder on every start and never gets to delete it, since the app leaves by `_exit`
 * (AppExit). Ours keeps one checked copy per version ([TdlibCopy]). The library's class of the same
 * name is left out of its jar (desktop/build.gradle.kts, StoreRuntimeJars).
 */
fun loadSystemLibrary() = TdlibCopy.load()
