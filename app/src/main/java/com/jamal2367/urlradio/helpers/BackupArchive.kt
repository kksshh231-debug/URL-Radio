/*
 * BackupArchive.kt
 * The .zip a backup is: the app's own folder, packed and unpacked
 *
 * Kept apart from BackupHelper - which needs a Context and a content Uri for the file picker -
 * so the packing rules can be checked on the JVM (see BackupArchiveTest). The rules that
 * matter are small but they are the ones a restore lives or dies by: where a file lands, that
 * a half-written temporary never travels, and that a file is never left half-written on the way
 * in.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream


object BackupArchive {

    /*
     * The half-written files the app's own writers leave behind for a moment
     * (FileHelper.writeTextFile, PodcastStore.write): collection.json.tmp and friends.
     * They carry the same bytes as their target usually, but one taken mid-write carries
     * fewer - and a restore that put one back would be a restore of half a collection.
     */
    private const val TEMPORARY_SUFFIX = ".tmp"

    /* Written beside its target first, then moved over it: see unpack() */
    private const val RESTORING_SUFFIX = ".restoring"

    /* Where the radio collection lives inside the app's folder */
    const val COLLECTION_ENTRY: String = "collection/collection.json"

    /* How much of a file is copied at a time */
    private const val BUFFER_SIZE = 8 * 1024


    /* What an unpack did, so the caller can say more than "restored" */
    data class Report(
        val files: Int = 0,
        val failed: Int = 0,
        /* a collection.json was among the entries - whether it is usable is the caller's check */
        val hasCollection: Boolean = false,
    )


    /* Packs everything under the given folder into a zip */
    fun pack(sourceFolder: File, output: OutputStream) {
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            packFolder(zip, sourceFolder, String())
        }
    }


    /*
     * Unpacks a zip into the given folder, entry paths kept exactly as they are inside it.
     *
     * Each file is written beside its destination and moved into place afterwards. Written
     * straight to the destination - which is what this used to do - collection.json is
     * truncated first and filled a chunk at a time, and anything that reads it in that window
     * (the player service picking up the restore, the widget, an app shortcut) finds a broken
     * file: Gson rejects it and the app starts with no stations at all. Moving the finished
     * file over the old one leaves a reader with the old collection or the new one, never
     * half of either.
     */
    fun unpack(destinationFolder: File, input: InputStream): Report {
        var files = 0
        var failed = 0
        var hasCollection = false
        val buffer = ByteArray(BUFFER_SIZE)
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val name: String = entry.name
                if (!entry.isDirectory && !name.endsWith(TEMPORARY_SUFFIX, ignoreCase = true)) {
                    val target: File? = entryFile(destinationFolder, name)
                    if (target == null) {
                        // an entry that would land outside the app's folder: a zip slip
                        failed++
                    } else {
                        try {
                            write(zip, target, buffer)
                            files++
                            if (name == COLLECTION_ENTRY) hasCollection = true
                        } catch (e: Exception) {
                            failed++
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return Report(files, failed, hasCollection)
    }


    /* Copies one entry to its destination, through a temporary file beside it */
    private fun write(zip: ZipInputStream, target: File, buffer: ByteArray) {
        val parent: File? = target.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
            throw IOException("Unable to create directory $parent")
        }
        val temporary = File(parent, target.name + RESTORING_SUFFIX)
        FileOutputStream(temporary).use { output ->
            var read: Int = zip.read(buffer)
            while (read != -1) {
                output.write(buffer, 0, read)
                read = zip.read(buffer)
            }
        }
        if (!temporary.renameTo(target)) {
            // a rename can be refused (some file systems do not replace an existing file):
            // copy over it instead, which is still a complete file by the time it lands
            temporary.copyTo(target, overwrite = true)
            temporary.delete()
        }
    }


    /* Compresses one folder, its sub folders under their own path inside the zip */
    private fun packFolder(zip: ZipOutputStream, source: File, parentPath: String) {
        if (!source.isDirectory) return
        val data = ByteArray(BUFFER_SIZE)
        // a listing that cannot be read is a folder that cannot be packed - nothing to add
        for (file in source.listFiles() ?: return) {
            if (file.name.endsWith(TEMPORARY_SUFFIX, ignoreCase = true)) continue
            if (file.name.endsWith(RESTORING_SUFFIX, ignoreCase = true)) continue
            // always "/" - the separator a zip is defined in, whatever the platform uses
            val path: String = if (parentPath.isEmpty()) file.name else "$parentPath/${file.name}"
            if (file.isDirectory) {
                packFolder(zip, file, path)
            } else {
                FileInputStream(file).use { input ->
                    BufferedInputStream(input).use { buffered ->
                        zip.putNextEntry(ZipEntry(path).apply {
                            time = file.lastModified()
                            size = file.length()
                        })
                        var read: Int = buffered.read(data)
                        while (read != -1) {
                            zip.write(data, 0, read)
                            read = buffered.read(data)
                        }
                    }
                }
            }
        }
    }


    /*
     * The file an entry names inside the destination folder, or null when it would land
     * outside it - the zip slip guard, the same one getFile() next to the restore used to be.
     */
    private fun entryFile(destinationFolder: File, name: String): File? {
        val destinationFile = File(destinationFolder, name)
        val destinationFolderPath: String = destinationFolder.canonicalPath
        val destinationFilePath: String = try {
            destinationFile.canonicalPath
        } catch (e: IOException) {
            return null
        }
        if (!destinationFilePath.startsWith(destinationFolderPath + File.separator)) return null
        return destinationFile
    }
}
