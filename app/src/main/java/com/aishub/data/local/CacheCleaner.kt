package com.aishub.data.local

import android.content.Context
import com.aishub.data.local.chroot.ChrootSetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sizes and clears the cached files the app and its Linux environments keep only to be faster next time: downloaded
 * packages (apt, npm, pip, build tools), tool registries and the app's own caches. Everything here is rebuilt or
 * re-downloaded when needed — chats, files and settings live elsewhere and are never touched.
 */
object CacheCleaner {

    /** Every cache folder on this phone: the app's own, the Termux environment's, the Ubuntu chroot's. */
    private fun spots(context: Context): List<File> {
        val spots = mutableListOf<File>()
        runCatching { context.cacheDir }.getOrNull()?.let { spots += it }
        runCatching { context.codeCacheDir }.getOrNull()?.let { spots += it }
        runCatching { context.externalCacheDir }.getOrNull()?.let { spots += it }
        if (LocalEnvironmentManager.isInstalled(context)) {
            val prefix = LocalEnvironmentManager.getPrefixDir(context)
            val home = LocalEnvironmentManager.getHomeDir(context)
            // the apt package downloads: the biggest one-off cache after a long install session
            spots += File(prefix, "var/cache/apt/archives")
            // the home cache: pip, gradle, fontconfig, agent tools, desktop shader caches — all regenerable
            spots += File(home, ".cache")
            spots += File(home, ".npm/_cacache")
            spots += File(home, ".gradle/caches")
            spots += File(home, ".cargo/registry")
            spots += File(home, "go/pkg/mod")
            spots += File(home, ".nuget/packages")
        }
        ChrootSetup.install()?.let { install ->
            val root = File(install.path)
            val home = File(root, "home/${install.user}")
            spots += File(root, "var/cache/apt/archives")
            spots += File(home, ".cache")
            spots += File(home, ".npm/_cacache")
            spots += File(home, ".gradle/caches")
            spots += File(home, ".cargo/registry")
            spots += File(home, "go/pkg/mod")
            spots += File(home, ".nuget/packages")
        }
        // a spot that does not exist yet simply has nothing in it
        return spots.distinct().filter { it.isDirectory }
    }

    /** The bytes under one folder; an unreadable folder counts as empty instead of failing the sweep. */
    private fun sizeOf(dir: File): Long = runCatching {
        var sum = 0L
        dir.walkBottomUp().forEach { if (it.isFile) sum += it.length() }
        sum
    }.getOrDefault(0L)

    /** The total bytes of every cache folder on the phone. */
    suspend fun sizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        spots(context).sumOf { sizeOf(it) }
    }

    /** Deletes the contents of every cache folder (the folders themselves stay, recreated empty as needed). */
    suspend fun clear(context: Context): Long = withContext(Dispatchers.IO) {
        spots(context).sumOf { dir ->
            val freed = sizeOf(dir)
            dir.listFiles()?.forEach { child -> child.deleteRecursively() }
            freed
        }
    }
}
