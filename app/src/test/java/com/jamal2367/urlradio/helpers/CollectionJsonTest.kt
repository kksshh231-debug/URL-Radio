/*
 * CollectionJsonTest.kt
 * JVM tests for the collection file a backup carries: what a restore may hand the app, and
 * whether the station a tap names can be found again afterwards.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import com.jamal2367.urlradio.core.Collection
import com.jamal2367.urlradio.core.Folder
import com.jamal2367.urlradio.core.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class CollectionJsonTest {

    private val collectionJson = """
        {
          "version": 0,
          "modificationDate": "12/4/26 05:40 PM",
          "stations": [
            {
              "uuid": "11111111-1111-4111-8111-111111111111",
              "name": "KBS 1라디오",
              "streamUris": ["http://example.org/kbs1"],
              "stream": 0,
              "streamContent": "audio/mpeg",
              "modificationDate": "12/1/26 09:00 AM"
            }
          ]
        }
    """.trimIndent()


    @Test
    fun `a collection is written and read back as it was`() {
        val folder = Folder(name = "국내")
        val station = Station(
            uuid = "22222222-2222-4222-8222-222222222222",
            folderId = folder.uuid,
            name = "MBC 표준FM",
            streamUris = mutableListOf("http://example.org/mbc"),
            streamContent = "audio/mpeg",
            modificationDate = Date(),
        )
        val collection = Collection(
            stations = mutableListOf(station),
            folders = mutableListOf(folder),
            modificationDate = Date(),
        )

        val restored: Collection? = CollectionJson.fromJson(CollectionJson.toJson(collection))

        assertNotNull(restored)
        assertEquals(1, restored!!.stations.size)
        assertEquals("22222222-2222-4222-8222-222222222222", restored.stations[0].uuid)
        assertEquals("http://example.org/mbc", restored.stations[0].getStreamUri())
        assertEquals(folder.uuid, restored.stations[0].folderId)
        assertEquals("국내", CollectionHelper.getFolderName(restored, restored.stations[0].folderId))
    }


    @Test
    fun `a file without folders and folder membership is repaired`() {
        // a collection.json written before folders existed - and every backup of one
        val restored: Collection? = CollectionJson.fromJson(collectionJson)

        assertNotNull(restored)
        val station: Station = restored!!.stations[0]
        assertEquals("11111111-1111-4111-8111-111111111111", station.uuid)
        assertEquals("", station.folderId)
        assertEquals("http://example.org/kbs1", station.getStreamUri())
        assertTrue(restored.folders.isEmpty())
        assertNotNull(restored.modificationDate)
    }


    @Test
    fun `a station without a uuid gets one, so it can be found again`() {
        // what Gson leaves of a hand-edited or foreign file: the field is simply absent
        val json = """
            {"stations": [{"name": "기상청", "streamUris": ["http://example.org/weather"]}]}
        """.trimIndent()

        val restored: Collection? = CollectionJson.fromJson(json)

        assertNotNull(restored)
        val station: Station = restored!!.stations[0]
        assertTrue(station.uuid.isNotEmpty())
        assertEquals(station, CollectionHelper.findStation(restored, station.uuid))
    }


    @Test
    fun `a stream index past the addresses falls back to the first one`() {
        val json = """
            {"stations": [{"uuid": "u1", "name": "SBS", "streamUris": ["http://example.org/sbs"], "stream": 3}]}
        """.trimIndent()

        val restored: Collection? = CollectionJson.fromJson(json)

        assertEquals(0, restored!!.stations[0].stream)
        assertEquals("http://example.org/sbs", restored.stations[0].getStreamUri())
    }


    @Test
    fun `a station with no address answers with none instead of failing`() {
        val json = """{"stations": [{"uuid": "u1", "name": "무주소"}]}"""

        val restored: Collection? = CollectionJson.fromJson(json)

        assertEquals("", restored!!.stations[0].getStreamUri())
    }


    @Test
    fun `a media id the collection does not hold is reported as unknown`() {
        val collection: Collection = CollectionJson.fromJson(collectionJson)!!

        assertNotNull(CollectionHelper.findStation(collection, "11111111-1111-4111-8111-111111111111"))
        // from a tag tab the id is "#tag/uuid"
        assertNotNull(CollectionHelper.findStation(collection, "#국내/11111111-1111-4111-8111-111111111111"))
        // this is the one that used to come back as the first station - and played it
        assertNull(CollectionHelper.findStation(collection, "33333333-3333-4333-8333-333333333333"))
    }


    @Test
    fun `a file that holds no collection is not taken for an empty one`() {
        assertNull(CollectionJson.fromJson("<html>not a backup</html>"))
        assertNull(CollectionJson.fromJson(""))
        // Gson reads the literal null as null, which is not a collection either
        assertNull(CollectionJson.fromJson("null"))
    }
}
