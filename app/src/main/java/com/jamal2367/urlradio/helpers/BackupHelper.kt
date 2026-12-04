/*
 * BackupHelper.kt
 * Implements the BackupHelper object
 * A BackupHelper provides helper methods for backing up and restoring the radio station collection
 *
 * This file is part of
 * TRANSISTOR - Radio App for Android
 *
 * Copyright (c) 2015-22 - Y20K.org
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */


package com.jamal2367.urlradio.helpers

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import com.jamal2367.urlradio.Keys
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Collection
import java.io.File
import java.io.InputStream
import java.io.OutputStream


object BackupHelper {


    /* Define log tag */
    private val tag: String = BackupHelper::class.java.simpleName


    /* What a restore did, so the caller can say what happened rather than "restored, probably" */
    data class RestoreReport(
        /* files that landed in the app's folder */
        val files: Int,
        /* entries that could not be written */
        val failed: Int,
        /* the restored collection was read and taken over */
        val collectionRestored: Boolean,
        /* the backup's collection.json was not a collection - the old one was kept */
        val collectionRejected: Boolean,
    )


    /*
     * Compresses all files in the app's external files directory into destination zip file.
     *
     * Reports progress through [onMessage] instead of showing a Snack bar itself: a helper
     * has no business owning a View, and the Compose UI shows the message on its own
     * SnackbarHost. The message comes after the packing, so it tells whether it worked.
     */
    fun backup(context: Context, destinationUri: Uri, onMessage: (String) -> Unit = {}) {
        val sourceFolder: File? = context.getExternalFilesDir("")
        if (sourceFolder == null || !sourceFolder.isDirectory) {
            Log.e(tag, "Unable to access External Storage.")
            onMessage(context.getString(R.string.snackbar_backup_failed))
            return
        }
        val resolver: ContentResolver = context.contentResolver
        val written: Boolean = try {
            val outputStream: OutputStream? = resolver.openOutputStream(destinationUri)
            if (outputStream == null) {
                false
            } else {
                outputStream.use { BackupArchive.pack(sourceFolder, it) }
                true
            }
        } catch (e: Exception) {
            Log.e(tag, "Unable to write the backup. $e")
            false
        }
        onMessage(
            if (written) {
                "${FileHelper.getFileName(context, destinationUri)} " +
                    context.getString(R.string.snackbar_backed_up)
            } else {
                context.getString(R.string.snackbar_backup_failed)
            }
        )
    }


    /*
     * Extracts a zip backup file and restores files and folders.
     *
     * Two things happen after the files are in place, and both are why a restored backup used
     * to leave the radio unable to play anything:
     *
     * - The restored collection is read and saved again through CollectionHelper, so it carries
     *   the app's own stamp for "this is the collection now" and every holder of the collection
     *   (the station list, the player service) is told to read it. Announcing the file as it
     *   came out of the backup announced the stamp from the day the backup was made, which is
     *   older than the collection the app was holding - so the announcement was dropped as
     *   "nothing new" and the player service kept its old copy.
     * - A collection.json that does not parse is put back as it was, rather than leaving the app
     *   with no stations at all.
     */
    fun restore(context: Context, sourceUri: Uri): RestoreReport? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // bypass "ZipException" for Android 14 or above applications when zip file names contain "." or start with "/"
            dalvik.system.ZipPathValidator.clearCallback()
        }

        val destinationFolder: File? = context.getExternalFilesDir("")
        if (destinationFolder == null) {
            Log.e(tag, "Unable to access External Storage.")
            return null
        }
        val openedStream: InputStream? = try {
            context.contentResolver.openInputStream(sourceUri)
        } catch (e: Exception) {
            Log.e(tag, "Unable to open the backup. $e")
            null
        }
        if (openedStream == null) return null
        val sourceInputStream: InputStream = openedStream

        val collectionFile: File = File(
            context.getExternalFilesDir(Keys.FOLDER_COLLECTION),
            Keys.COLLECTION_FILE
        )
        // the collection as it stands, kept in memory for the length of the restore: a backup
        // that turns out to hold no usable collection must not cost the one that is there
        val previousCollection: ByteArray? = if (collectionFile.exists()) {
            runCatching { collectionFile.readBytes() }.getOrNull()
        } else {
            null
        }

        val report: BackupArchive.Report = sourceInputStream.use {
            BackupArchive.unpack(destinationFolder, it)
        }
        Log.v(tag, "Restored ${report.files} files, ${report.failed} failed.")

        var collectionRestored = false
        var collectionRejected = false
        if (report.hasCollection) {
            val text: String? = runCatching { collectionFile.readText() }.getOrNull()
            val restored: Collection? = text?.let { CollectionJson.fromJson(it) }
            if (restored == null) {
                // not a collection: put the old file back exactly as it was
                collectionRejected = true
                if (previousCollection != null) {
                    runCatching { collectionFile.writeBytes(previousCollection) }
                        .onFailure { Log.e(tag, "Unable to put the previous collection back. $it") }
                }
                Log.e(tag, "The backup carries a collection.json that is not a collection.")
            } else {
                /*
                 * Saved through the normal path: that stamps the file (and the preference that
                 * mirrors it) with "now", writes it atomically, and announces the change with
                 * that same stamp - which is what makes the station list and the player service
                 * read the restored collection. An empty collection is allowed through: the
                 * user picked this file, and a backup of an empty list restores an empty list.
                 */
                CollectionHelper.saveCollection(context, restored, async = false, allowEmpty = true)
                collectionRestored = true
            }
        }

        return RestoreReport(
            files = report.files,
            failed = report.failed,
            collectionRestored = collectionRestored,
            collectionRejected = collectionRejected,
        )
    }
}
