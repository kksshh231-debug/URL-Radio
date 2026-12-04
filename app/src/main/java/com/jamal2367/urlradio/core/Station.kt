/*
 * Station.kt
 * Implements the Station class
 * A Station object holds the base data of a radio
 *
 * This file is part of
 * TRANSISTOR - Radio App for Android
 *
 * Copyright (c) 2015-22 - Y20K.org
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */


package com.jamal2367.urlradio.core

import android.os.Parcelable
import androidx.annotation.Keep
import com.google.gson.annotations.Expose
import com.jamal2367.urlradio.Keys
import kotlinx.parcelize.Parcelize
import java.util.Date
import java.util.UUID


/*
 * Station class
 */
@Keep
@Parcelize
data class Station(
    @Expose val uuid: String = UUID.randomUUID().toString(),
    @Expose var starred: Boolean = false,
    /* uuid of the folder this station is filed in - empty means no folder */
    @Expose var folderId: String = String(),
    @Expose var name: String = String(),
    @Expose var nameManuallySet: Boolean = false,
    @Expose var streamUris: MutableList<String> = mutableListOf(),
    @Expose var stream: Int = 0,
    @Expose var streamContent: String = Keys.MIME_TYPE_UNSUPPORTED,
    @Expose var homepage: String = String(),
    @Expose var image: String = String(),
    @Expose var smallImage: String = String(),
    @Expose var imageColor: Int = -1,
    @Expose var imageManuallySet: Boolean = false,
    @Expose var remoteImageLocation: String = String(),
    @Expose var remoteStationLocation: String = String(),
    @Expose var modificationDate: Date = Keys.DEFAULT_DATE,
    @Expose var isPlaying: Boolean = false,
    @Expose var radioBrowserStationUuid: String = String(),
    @Expose var radioBrowserChangeUuid: String = String(),
    @Expose var bitrate: Int = 0,
    @Expose var codec: String = String(),
    // Clicks on radio-browser.info within the last 24 hours. Only shown in the search
    // results - without @Expose it is not written to the collection, so it never goes stale.
    var clickCount: Int = 0,
    // Folder name a playlist gave this station while it is being imported (#EXTGRP:, or a
    // "[Name]" prefix). Not written to the collection: the import turns it into a Folder
    // with a uuid of its own and files the station there - see CollectionHelper.addStations.
    var importGroup: String = String()
) : Parcelable {


    /* overrides toString method */
    override fun toString(): String {
        val stringBuilder: StringBuilder = StringBuilder()
        stringBuilder.append("Name: ${name}\n")
        if (streamUris.isNotEmpty()) stringBuilder.append("Stream: ${streamUris[stream]}\n")
        stringBuilder.append("Last Update: ${modificationDate}\n")
        stringBuilder.append("Content-Type: ${streamContent}\n")
        return stringBuilder.toString()
    }


    /* Getter for currently selected stream - empty when the station has no address at all */
    @Suppress("SENSELESS_COMPARISON")
    fun getStreamUri(): String {
        if (streamUris == null) return String()
        return streamUris.getOrNull(stream) ?: String()
    }


    /* Checks if a Station has the minimum required elements / data */
    fun isValid(): Boolean {
        return uuid.isNotEmpty() && name.isNotEmpty() && streamUris.isNotEmpty() && streamUris[stream].isNotEmpty() && modificationDate != Keys.DEFAULT_DATE && streamContent != Keys.MIME_TYPE_UNSUPPORTED
    }


    /* Creates a deep copy of a Station */
    fun deepCopy(): Station {
        return Station(
            uuid = uuid,
            starred = starred,
            folderId = folderId,
            name = name,
            nameManuallySet = nameManuallySet,
            streamUris = streamUris,
            stream = stream,
            streamContent = streamContent,
            homepage = homepage,
            image = image,
            smallImage = smallImage,
            imageColor = imageColor,
            imageManuallySet = imageManuallySet,
            remoteImageLocation = remoteImageLocation,
            remoteStationLocation = remoteStationLocation,
            modificationDate = modificationDate,
            isPlaying = isPlaying,
            radioBrowserStationUuid = radioBrowserStationUuid,
            radioBrowserChangeUuid = radioBrowserChangeUuid,
            bitrate = bitrate,
            codec = codec
        )
    }


    /*
     * This station under another uuid, every other field carried over as it is.
     *
     * What a station read from a file that lost its uuid needs: the uuid cannot be set on the
     * object afterwards (it is what identifies the station, and stays fixed), and a station
     * without one cannot be found again by the media session that is asked to play it. Fields
     * a broken file left null become what the constructor would have given them.
     */
    @Suppress("SENSELESS_COMPARISON")
    fun withUuid(newUuid: String): Station = Station(
        uuid = newUuid,
        starred = starred,
        folderId = folderId ?: String(),
        name = name ?: String(),
        nameManuallySet = nameManuallySet,
        streamUris = streamUris ?: mutableListOf(),
        stream = stream,
        streamContent = streamContent ?: Keys.MIME_TYPE_UNSUPPORTED,
        homepage = homepage ?: String(),
        image = image ?: String(),
        smallImage = smallImage ?: String(),
        imageColor = imageColor,
        imageManuallySet = imageManuallySet,
        remoteImageLocation = remoteImageLocation ?: String(),
        remoteStationLocation = remoteStationLocation ?: String(),
        modificationDate = modificationDate ?: Keys.DEFAULT_DATE,
        isPlaying = isPlaying,
        radioBrowserStationUuid = radioBrowserStationUuid ?: String(),
        radioBrowserChangeUuid = radioBrowserChangeUuid ?: String(),
        bitrate = bitrate,
        codec = codec ?: String()
    )
}
