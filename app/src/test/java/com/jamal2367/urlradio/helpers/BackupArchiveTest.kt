/*
 * BackupArchiveTest.kt
 * JVM tests for the .zip a backup is: where a file lands on the way out and on the way back
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupArchiveTest {

    @get:Rule
    val folder = TemporaryFolder()

    /* The app's own folder, as backup and restore see it: collection/, images/, ... inside it */
    private fun appFolder(name: String): File = folder.newFolder(name)

    private fun write(root: File, path: String, text: String): File {
        val file = File(root, path)
        file.parentFile?.mkdirs()
        file.writeText(text)
        return file
    }

    private fun pack(root: File): ByteArray {
        val bytes = ByteArrayOutputStream()
        BackupArchive.pack(root, bytes)
        return bytes.toByteArray()
    }


    @Test
    fun `a backup holds every file where the app keeps it`() {
        val source = appFolder("source")
        write(source, BackupArchive.COLLECTION_ENTRY, "{\"stations\":[]}")
        write(source, "collection/podcasts.json", "{\"podcasts\":[]}")
        write(source, "collection/podcast-progress.json", "{}")
        write(source, "images/8f14e45f-ea6f-4c1f-b7a9-8d0e0b0f8d61/station-image.jpg", "jpeg bytes")

        val bytes = pack(source)
        val entries: MutableList<String> = mutableListOf()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries.add(entry.name)
                entry = zip.nextEntry
            }
        }

        assertTrue(entries.contains(BackupArchive.COLLECTION_ENTRY))
        assertTrue(entries.contains("collection/podcasts.json"))
        assertTrue(entries.contains("images/8f14e45f-ea6f-4c1f-b7a9-8d0e0b0f8d61/station-image.jpg"))
    }


    @Test
    fun `restoring puts the files back where the app reads them`() {
        val source = appFolder("source")
        write(source, BackupArchive.COLLECTION_ENTRY, "{\"stations\":[]}")
        write(source, "collection/podcasts.json", "{\"podcasts\":[]}")
        write(source, "images/8f14e45f-ea6f-4c1f-b7a9-8d0e0b0f8d61/station-image.jpg", "jpeg bytes")
        val bytes = pack(source)

        // a fresh install of the app: the folder exists, its files do not
        val destination = appFolder("restored")
        val report = BackupArchive.unpack(destination, ByteArrayInputStream(bytes))

        assertTrue(report.hasCollection)
        assertEquals(0, report.failed)
        assertEquals(3, report.files)
        assertEquals("{\"stations\":[]}", File(destination, BackupArchive.COLLECTION_ENTRY).readText())
        assertEquals("{\"podcasts\":[]}", File(destination, "collection/podcasts.json").readText())
        assertEquals(
            "jpeg bytes",
            File(destination, "images/8f14e45f-ea6f-4c1f-b7a9-8d0e0b0f8d61/station-image.jpg").readText()
        )
    }


    @Test
    fun `restoring replaces the collection that is already there`() {
        val source = appFolder("source")
        write(source, BackupArchive.COLLECTION_ENTRY, "{\"stations\":[\"backup\"]}")
        val bytes = pack(source)

        val destination = appFolder("current")
        write(destination, BackupArchive.COLLECTION_ENTRY, "{\"stations\":[\"current\"]}")

        BackupArchive.unpack(destination, ByteArrayInputStream(bytes))

        assertEquals("{\"stations\":[\"backup\"]}", File(destination, BackupArchive.COLLECTION_ENTRY).readText())
    }


    @Test
    fun `half-written temporaries never travel`() {
        val source = appFolder("source")
        write(source, BackupArchive.COLLECTION_ENTRY, "{\"stations\":[]}")
        // what FileHelper.writeTextFile leaves behind for a moment while it saves
        write(source, "collection/collection.json.tmp", "{\"stations\":[\"hal")

        val bytes = pack(source)

        val destination = appFolder("restored")
        val report = BackupArchive.unpack(destination, ByteArrayInputStream(bytes))

        assertEquals(1, report.files)
        assertFalse(File(destination, "collection/collection.json.tmp").exists())
        assertEquals("{\"stations\":[]}", File(destination, BackupArchive.COLLECTION_ENTRY).readText())
    }


    @Test
    fun `an entry that would land outside the folder is refused`() {
        val evil = ByteArrayOutputStream()
        ZipOutputStream(evil).use { zip ->
            zip.putNextEntry(ZipEntry("../escaped.txt"))
            zip.write("nope".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(BackupArchive.COLLECTION_ENTRY))
            zip.write("{\"stations\":[]}".toByteArray())
            zip.closeEntry()
        }

        val parent = appFolder("device")
        val destination = File(parent, "files")
        destination.mkdirs()
        val report = BackupArchive.unpack(destination, ByteArrayInputStream(evil.toByteArray()))

        assertEquals(1, report.failed)
        assertEquals(1, report.files)
        assertTrue(report.hasCollection)
        assertFalse(File(parent, "escaped.txt").exists())
        assertEquals("{\"stations\":[]}", File(destination, BackupArchive.COLLECTION_ENTRY).readText())
    }
}
