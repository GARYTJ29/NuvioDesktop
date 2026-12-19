package com.nuvio.app.core.storage

import java.io.RandomAccessFile
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.Comparator
import java.util.UUID
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DesktopCacheTest {
    @Test
    fun jar_resources_are_installed_once_per_entry_version() {
        val namespace = "test-${UUID.randomUUID()}"
        val workDir = Files.createTempDirectory("desktop-cache-test")
        try {
            val first = byteArrayOf(1, 2, 3)
            val firstUrl = jarResource(workDir.resolve("first.jar"), first)
            val firstDirectory = DesktopCache.installVersionedResources(namespace, mapOf("lib.bin" to firstUrl))
            assertContentEquals(first, Files.readAllBytes(firstDirectory.resolve("lib.bin")))
            assertEquals(firstDirectory, DesktopCache.installVersionedResources(namespace, mapOf("lib.bin" to firstUrl)))

            val second = byteArrayOf(4, 5, 6, 7)
            val secondUrl = jarResource(workDir.resolve("second.jar"), second)
            val secondDirectory = DesktopCache.installVersionedResources(namespace, mapOf("lib.bin" to secondUrl))
            assertNotEquals(firstDirectory, secondDirectory)
            assertContentEquals(second, Files.readAllBytes(secondDirectory.resolve("lib.bin")))
        } finally {
            deleteRecursively(DesktopStorage.cacheDir.resolve(namespace))
            deleteRecursively(workDir)
        }
    }

    @Test
    fun file_resources_are_installed() {
        val namespace = "test-${UUID.randomUUID()}"
        val workDir = Files.createTempDirectory("desktop-cache-test")
        try {
            val source = workDir.resolve("lib.bin")
            Files.write(source, byteArrayOf(9, 8, 7))
            val directory = DesktopCache.installVersionedResources(namespace, mapOf("lib.bin" to source.toUri().toURL()))
            assertContentEquals(byteArrayOf(9, 8, 7), Files.readAllBytes(directory.resolve("lib.bin")))
        } finally {
            deleteRecursively(DesktopStorage.cacheDir.resolve(namespace))
            deleteRecursively(workDir)
        }
    }

    @Test
    fun old_versions_are_pruned_except_current_recent_and_in_use() {
        val root = Files.createTempDirectory("desktop-cache-prune-test")
        try {
            fun version(digit: Char, old: Boolean = true): Path {
                val directory = Files.createDirectory(root.resolve(digit.toString().repeat(24)))
                Files.write(directory.resolve("lib.dll"), byteArrayOf(1))
                Files.write(directory.resolve("extra.bin"), byteArrayOf(2))
                if (old) Files.setLastModifiedTime(directory, FileTime.fromMillis(0))
                return directory
            }
            val current = version('a')
            val stale = version('b')
            val recent = version('c', old = false)
            val inUse = version('d')
            val unrelated = Files.createDirectory(root.resolve("other"))
            Files.setLastModifiedTime(unrelated, FileTime.fromMillis(0))

            val isWindows = System.getProperty("os.name").startsWith("Windows")
            // RandomAccessFile blocks deletion on Windows, like a loaded DLL does.
            RandomAccessFile(inUse.resolve("lib.dll").toFile(), "r").use {
                DesktopCache.pruneOldVersions(current, "lib.dll")
                if (isWindows) {
                    assertTrue(Files.exists(inUse.resolve("lib.dll")))
                    assertTrue(Files.exists(inUse.resolve("extra.bin")))
                }
            }

            assertFalse(Files.exists(stale))
            assertTrue(Files.exists(current.resolve("lib.dll")))
            assertTrue(Files.exists(recent.resolve("lib.dll")))
            assertTrue(Files.exists(unrelated))
        } finally {
            deleteRecursively(root)
        }
    }

    private fun jarResource(jar: Path, bytes: ByteArray): URL {
        JarOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(JarEntry("native/lib.bin"))
            output.write(bytes)
            output.closeEntry()
        }
        return URL("jar:${jar.toUri()}!/native/lib.bin")
    }

    private fun deleteRecursively(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
