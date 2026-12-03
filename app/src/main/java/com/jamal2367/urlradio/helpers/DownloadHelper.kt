/*
 * DownloadHelper.kt
 * Implements the DownloadHelper object
 * A DownloadHelper provides helper methods for downloading files
 *
 * This file is part of
 * TRANSISTOR - Radio App for Android
 *
 * Copyright (c) 2015-22 - Y20K.org
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */


package com.jamal2367.urlradio.helpers

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import com.jamal2367.urlradio.Keys
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Collection
import com.jamal2367.urlradio.core.Station
import com.jamal2367.urlradio.extensions.copy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.StringTokenizer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap


/*
 * DownloadHelper object
 */
object DownloadHelper {


    /* Define log tag */
    private val tag: String = DownloadHelper::class.java.simpleName


    /* Main class variables */
    private lateinit var collection: Collection
    private lateinit var downloadManager: DownloadManager
    private lateinit var activeDownloads: ArrayList<Long>
    private lateinit var modificationDate: Date

    /*
     * Station images are not asked of DownloadManager any more, and not all at once.
     *
     * enqueueDownload handed a whole playlist's logos to DownloadManager in one loop; with the
     * 150-station list that was 150 requests at the same moment, and the ones from
     * cdn.inlive.co.kr came back partly missing. Images now go through StationImageFetcher,
     * a few at a time (ImageDownloadPlan), with one retry - and one gate for the whole app, so
     * an import's logos and a "refresh all images" still share the same limit.
     */
    private val imageGate: Semaphore = Semaphore(ImageDownloadPlan.Concurrency)
    private val imageScope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + IO) }
    /** One collection write at a time: each arriving image saves the collection. */
    private val imageApplyLock: Mutex = Mutex()
    /**
     * Addresses already on their way. A playlist import asks per station, and a dozen stations
     * can name the same logo (the 세이캐스트 letter badges do): the image is then fetched once
     * and CollectionHelper sets it on every station that names it.
     */
    private val imagesInFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()


    /* Download station playlists */
    fun downloadPlaylists(context: Context, playlistUrlStrings: Array<String>) {
        // initialize main class variables, if necessary
        initialize(context)
        // convert array
        val uris: Array<Uri> =
            Array(playlistUrlStrings.size) { index -> playlistUrlStrings[index].toUri() }
        // enqueue playlists
        enqueueDownload(context, uris, Keys.FILE_TYPE_PLAYLIST)
    }


    /* Refresh image of given station */
    fun updateStationImage(context: Context, station: Station) {
        // initialize main class variables, if necessary
        initialize(context)
        // check if station has an image reference
        if (station.remoteImageLocation.isNotEmpty()) {
            CollectionHelper.clearImagesFolder(context, station)
            fetchStationImages(context, listOf(station.remoteImageLocation))
        }
    }


    /* Updates all station images */
    fun updateStationImages(context: Context) {
        // initialize main class variables, if necessary
        initialize(context)
        // re-download all station images
        PreferencesHelper.saveLastUpdateCollection()
        val addresses: List<String> = collection.stations
            .filter { !it.imageManuallySet }
            .map { it.remoteImageLocation }
        Log.i(
            tag,
            "Updating all station images: ${ImageDownloadPlan.addresses(addresses).size} logo addresses."
        )
        fetchStationImages(context, addresses)
    }


    /*
     * Fetches station logos, a few at a time, and gives each one to the station(s) that name
     * it. Returns at once; the run continues on its own scope so the calling screen is never
     * held up by 150 downloads.
     */
    private fun fetchStationImages(context: Context, addresses: List<String>) {
        val wanted: List<String> = ImageDownloadPlan.addresses(addresses)
            .filter { address -> imagesInFlight.add(address) }
        if (wanted.isEmpty()) return
        val appContext: Context = context.applicationContext
        imageScope.launch {
            try {
                val outcome: ImageDownloadPlan.Outcome = ImageDownloadPlan.run(wanted, imageGate) { address ->
                    fetchStationImage(appContext, address)
                }
                if (outcome.isComplete) {
                    Log.i(tag, "Station images: all ${outcome.requested} received.")
                } else {
                    Log.w(
                        tag,
                        "Station images: ${outcome.succeeded}/${outcome.requested} received, " +
                            "still missing: ${outcome.failed.joinToString()}"
                    )
                    UserMessages.notify(
                        appContext.getString(R.string.snackbar_station_images_incomplete, outcome.failed.size)
                    )
                }
            } finally {
                wanted.forEach { imagesInFlight.remove(it) }
            }
        }
    }


    /* Downloads one logo to a file of ours and stores it as the image of every station naming it */
    private suspend fun fetchStationImage(context: Context, address: String): Boolean {
        val image: StationImageFetcher.Image = StationImageFetcher.fetch(address) ?: return false
        val folder = File(context.cacheDir, CACHE_FOLDER_IMAGES)
        // unique per address: two logos with the same file name must not overwrite each other
        val file = File(folder, "${UUID.nameUUIDFromBytes(address.toByteArray())}.${image.extension}")
        return try {
            folder.mkdirs()
            file.writeBytes(image.bytes)
            imageApplyLock.withLock {
                // the collection may have been rewritten while this image was on its way
                initialize(context)
                collection = CollectionHelper.setStationImageWithRemoteLocation(
                    context,
                    collection,
                    file.toUri().toString(),
                    address,
                    false
                )
            }
            true
        } catch (e: IOException) {
            Log.w(tag, "Unable to store the image $address: $e")
            false
        } catch (e: Exception) {
            Log.w(tag, "Unable to set the image $address: $e")
            false
        } finally {
            file.delete()
        }
    }


    /* Processes a given download ID */
    fun processDownload(context: Context, downloadId: Long) {
        // initialize main class variables, if necessary
        initialize(context)
        // get local Uri in content://downloads/all_downloads/ for download ID
        val downloadResult: Uri? = downloadManager.getUriForDownloadedFile(downloadId)
        if (downloadResult == null) {
            val downloadErrorCode: Int = getDownloadError(downloadId)
            val downloadErrorFileName: String = getDownloadFileName(downloadManager, downloadId)
            UserMessages.notify(
                "${context.getString(R.string.snackbar_error_download_error)}: $downloadErrorFileName ($downloadErrorCode)"
            )
            Log.w(
                tag,
                "Download not successful: File name = $downloadErrorFileName Error code = $downloadErrorCode"
            )
            removeFromActiveDownloads(arrayOf(downloadId), deleteDownload = true)
            return
        } else {
            val localFileUri: Uri = downloadResult
            // get remote URL for download ID
            val remoteFileLocation: String = getRemoteFileLocation(downloadManager, downloadId)
            // determine what to do
            val fileType = FileHelper.getContentType(context, localFileUri)
            if ((fileType in Keys.MIME_TYPES_M3U || fileType in Keys.MIME_TYPES_PLS) && CollectionHelper.isNewStation(
                    collection,
                    remoteFileLocation
                )
            ) {
                addStation(context, localFileUri, remoteFileLocation)
            } else if ((fileType in Keys.MIME_TYPES_M3U || fileType in Keys.MIME_TYPES_PLS) && !CollectionHelper.isNewStation(
                    collection,
                    remoteFileLocation
                )
            ) {
                updateStation(context, localFileUri, remoteFileLocation)
            } else if (fileType in Keys.MIME_TYPES_IMAGE) {
                collection = CollectionHelper.setStationImageWithRemoteLocation(
                    context,
                    collection,
                    localFileUri.toString(),
                    remoteFileLocation,
                    false
                )
            } else if (fileType in Keys.MIME_TYPES_FAVICON) {
                collection = CollectionHelper.setStationImageWithRemoteLocation(
                    context,
                    collection,
                    localFileUri.toString(),
                    remoteFileLocation,
                    false
                )
            }
            // remove ID from active downloads
            removeFromActiveDownloads(arrayOf(downloadId))
        }
    }


    /* Initializes main class variables of DownloadHelper, if necessary */
    private fun initialize(context: Context) {
        if (!this::modificationDate.isInitialized) {
            modificationDate = PreferencesHelper.loadCollectionModificationDate()
        }
        if (!this::collection.isInitialized || CollectionHelper.isNewerCollectionAvailable(
                modificationDate
            )
        ) {
            collection = FileHelper.readCollection(context)
            modificationDate = PreferencesHelper.loadCollectionModificationDate()
        }
        if (!this::downloadManager.isInitialized) {
            FileHelper.clearFolder(context.getExternalFilesDir(Keys.FOLDER_TEMP), 0)
            downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        }
        if (!this::activeDownloads.isInitialized) {
            activeDownloads = getActiveDownloads()
        }
    }


    private const val MAX_FILE_NAME_LENGTH = 100

    /** Where a fetched logo waits until it has been scaled into the station's own folder. */
    private const val CACHE_FOLDER_IMAGES = "station-images"


    /* Enqueues an Array of files in DownloadManager */
    private fun enqueueDownload(
        context: Context,
        uris: Array<Uri>,
        type: Int,
        ignoreWifiRestriction: Boolean = false
    ) {
        // determine allowed network types
        val allowedNetworkTypes: Int = determineAllowedNetworkTypes(type, ignoreWifiRestriction)
        // enqueue downloads
        val newIds = LongArray(uris.size)
        for (i in uris.indices) {
            Log.v(tag, "DownloadManager enqueue: ${uris[i]}")
            // check if valid url and prevent double download
            val uri: Uri = uris[i]
            val scheme: String = uri.scheme ?: String()
            val pathSegments: List<String> = uri.pathSegments
            if (scheme.startsWith("http") && isNotInDownloadQueue(uri.toString()) && pathSegments.isNotEmpty()) {
                // The last part of the address becomes the file name. Android refuses names with
                // characters such as ":" - logo addresses like ".../urn:ard:image:52fd" have them -
                // and that refusal used to end whatever was adding stations at the time.
                val fileName: String = pathSegments.last()
                    .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
                    .take(MAX_FILE_NAME_LENGTH)
                    .ifBlank { "download" }
                try {
                    val request: DownloadManager.Request = DownloadManager.Request(uri)
                        .setAllowedNetworkTypes(allowedNetworkTypes)
                        .setTitle(fileName)
                        .setDestinationInExternalFilesDir(context, Keys.FOLDER_TEMP, fileName)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                    newIds[i] = downloadManager.enqueue(request)
                    activeDownloads.add(newIds[i])
                } catch (e: Exception) {
                    // one download that cannot be queued costs that file, not the others
                    Log.w(tag, "Unable to queue download of $uri: $e")
                }
            }
        }
        setActiveDownloads(activeDownloads)
    }


    /* Checks if a file is not yet in download queue */
    private fun isNotInDownloadQueue(remoteFileLocation: String): Boolean {
        val activeDownloadsCopy = activeDownloads.copy()
        activeDownloadsCopy.forEach { downloadId ->
            if (getRemoteFileLocation(downloadManager, downloadId) == remoteFileLocation) {
                Log.w(tag, "File is already in download queue: $remoteFileLocation")
                return false
            }
        }
        Log.v(tag, "File is not in download queue.")
        return true
    }


    /* Safely remove given download IDs from activeDownloads and delete download if requested */
    private fun removeFromActiveDownloads(
        downloadIds: Array<Long>,
        deleteDownload: Boolean = false
    ): Boolean {
        // remove download ids from activeDownloads
        val success: Boolean =
            activeDownloads.removeAll { downloadId -> downloadIds.contains(downloadId) }
        if (success) {
            setActiveDownloads(activeDownloads)
        }
        // optionally: delete download
        if (deleteDownload) {
            downloadIds.forEach { downloadId -> downloadManager.remove(downloadId) }
        }
        return success
    }


    /* Reads station playlist file and adds it to collection */
    private fun addStation(context: Context, localFileUri: Uri, remoteFileLocation: String) {
        // read station playlist
        val station: Station = CollectionHelper.createStationFromPlaylistFile(
            context,
            localFileUri,
            remoteFileLocation
        )
        // detect content type on background thread
        CoroutineScope(IO).launch {
            val deferred: Deferred<NetworkHelper.ContentType> =
                async(Dispatchers.Default) { NetworkHelper.detectContentTypeSuspended(station.getStreamUri()) }
            // wait for result
            val contentType: NetworkHelper.ContentType = deferred.await()
            // set content type
            station.streamContent = contentType.type
            // add station and save collection
            withContext(Main) {
                collection = CollectionHelper.addStation(context, collection, station)
            }
        }
    }


    /* Reads station playlist file and updates it in collection */
    private fun updateStation(context: Context, localFileUri: Uri, remoteFileLocation: String) {
        // read station playlist
        val station: Station = CollectionHelper.createStationFromPlaylistFile(
            context,
            localFileUri,
            remoteFileLocation
        )
        // detect content type on background thread
        CoroutineScope(IO).launch {
            val deferred: Deferred<NetworkHelper.ContentType> =
                async(Dispatchers.Default) { NetworkHelper.detectContentTypeSuspended(station.getStreamUri()) }
            // wait for result
            val contentType: NetworkHelper.ContentType = deferred.await()
            // update content type
            station.streamContent = contentType.type
            // update station and save collection
            withContext(Main) {
                collection = CollectionHelper.updateStation(context, collection, station)
            }
        }
    }


    /* Saves active downloads (IntArray) to shared preferences */
    private fun setActiveDownloads(activeDownloads: ArrayList<Long>) {
        val builder = StringBuilder()
        for (i in activeDownloads.indices) {
            builder.append(activeDownloads[i]).append(",")
        }
        var activeDownloadsString: String = builder.toString()
        if (activeDownloadsString.isEmpty()) {
            activeDownloadsString = Keys.ACTIVE_DOWNLOADS_EMPTY
        }
        PreferencesHelper.saveActiveDownloads(activeDownloadsString)
    }


    /* Loads active downloads (IntArray) from shared preferences */
    private fun getActiveDownloads(): ArrayList<Long> {
        var inactiveDownloadsFound = false
        val activeDownloadsList: ArrayList<Long> = arrayListOf()
        val activeDownloadsString: String = PreferencesHelper.loadActiveDownloads()
        val count = activeDownloadsString.split(",").size - 1
        val tokenizer = StringTokenizer(activeDownloadsString, ",")
        repeat(count) {
            val token = tokenizer.nextToken().toLong()
            when (isDownloadActive(token)) {
                true -> activeDownloadsList.add(token)
                false -> inactiveDownloadsFound = true
            }
        }
        if (inactiveDownloadsFound) setActiveDownloads(activeDownloadsList)
        return activeDownloadsList
    }


    /* Determines the remote file location (the original URL) */
    private fun getRemoteFileLocation(downloadManager: DownloadManager, downloadId: Long): String {
        var remoteFileLocation = ""
        val cursor: Cursor =
            downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
        if (cursor.count > 0) {
            cursor.moveToFirst()
            remoteFileLocation =
                cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI))
        }
        return remoteFileLocation
    }


    /* Determines the file name for given download id (the original URL) */
    private fun getDownloadFileName(downloadManager: DownloadManager, downloadId: Long): String {
        var remoteFileLocation = ""
        val cursor: Cursor =
            downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
        if (cursor.count > 0) {
            cursor.moveToFirst()
            remoteFileLocation =
                cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE))
        }
        return remoteFileLocation
    }


    /* Checks if a given download ID represents a finished download */
    private fun isDownloadActive(downloadId: Long): Boolean {
        var downloadStatus: Int = -1
        val cursor: Cursor =
            downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
        if (cursor.count > 0) {
            cursor.moveToFirst()
            downloadStatus =
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
        }
        return downloadStatus == DownloadManager.STATUS_RUNNING
    }


    /* Retrieves reason of download error - returns http error codes plus error codes found here check: https://developer.android.com/reference/android/app/DownloadManager */
    private fun getDownloadError(downloadId: Long): Int {
        var reason: Int = -1
        val cursor: Cursor =
            downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
        if (cursor.count > 0) {
            cursor.moveToFirst()
            val downloadStatus =
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            if (downloadStatus == DownloadManager.STATUS_FAILED) {
                reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            }
        }
        return reason
    }


    /* Determine allowed network type */
    private fun determineAllowedNetworkTypes(type: Int, ignoreWifiRestriction: Boolean): Int {
        var allowedNetworkTypes: Int =
            (DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE)
        // restrict download of audio files to Wi-Fi if necessary
        if (type == Keys.FILE_TYPE_AUDIO) {
            if (!ignoreWifiRestriction && !PreferencesHelper.downloadOverMobile()) {
                allowedNetworkTypes = DownloadManager.Request.NETWORK_WIFI
            }
        }
        return allowedNetworkTypes
    }

}
