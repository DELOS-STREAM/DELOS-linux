package com.limelight.utils

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.media.tv.TvContract
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

/** The row against an in-memory TV provider, as a launcher reads it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvChannelHelperTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var tv: FakeTvProvider
    private val pc = ComputerDetails().apply { name = "Gaming PC"; uuid = "pc-1" }

    @Before fun setUp() {
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        tv = Robolectric.buildContentProvider(FakeTvProvider::class.java).create(TvContract.AUTHORITY).get()
    }

    @After fun tearDown() {
        File(context.filesDir, TvProgramArt.DIR).deleteRecursively()
    }

    private fun idle() = TvChannelHelper.WORKER.submit {}.get(10, TimeUnit.SECONDS)

    private fun launch(vararg ids: Int) {
        ids.forEach { TvChannelHelper(context).reportGameLaunched(pc, NvApp("Game $it", null, it, false)) }
        idle()
    }

    /** The programs as the launcher orders them: heaviest first, the later row on equal weight. */
    private fun row(): List<String> = tv.programs.entries
        .sortedWith(compareByDescending<Map.Entry<Long, ContentValues>> { it.value.getAsInteger(TvContract.PreviewPrograms.COLUMN_WEIGHT) }.thenByDescending { it.key })
        .map { it.value.getAsString(TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID) }

    private fun card(appId: Int) = TvProgramArt.file(context.filesDir, pc.uuid, appId)

    @Test fun aStartedGameGetsAWideCardInItsPcsChannel() {
        launch(5)
        assertEquals(1, tv.channels.size)
        val channel = tv.channels.values.single()
        assertEquals("Gaming PC", channel.getAsString(TvContract.Channels.COLUMN_DISPLAY_NAME))
        val program = tv.programs.values.single()
        assertEquals("Game 5", program.getAsString(TvContract.PreviewPrograms.COLUMN_TITLE))
        assertEquals(TvContract.PreviewPrograms.ASPECT_RATIO_16_9, program.getAsInteger(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO))
        val art = Uri.parse(program.getAsString(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI))
        assertEquals(listOf("tvcard", "pc-1", "5"), art.pathSegments)
        assertTrue(card(5).isFile)
        // Selecting it opens the signed shortcut, the tunnel entrance every shortcut uses
        assertTrue(program.getAsString(TvContract.PreviewPrograms.COLUMN_INTENT_URI).contains("com.limelight.ShortcutTrampoline"))
    }

    @Test fun theRowKeepsTheNewestGamesNewestFirst() {
        launch(*(1..12).toList().toIntArray())
        assertEquals((12 downTo 3).map { "$it" }, row())
        assertFalse(card(1).exists())
        assertFalse(card(2).exists())
        // Starting an old game again brings it to the front without a second program
        launch(3)
        assertEquals("3", row().first())
        assertEquals(10, tv.programs.size)
    }

    @Test fun gamesThePcNoLongerListsLeaveTheRow() {
        launch(1, 2, 3)
        TvChannelHelper(context).appsChanged(pc.uuid, listOf(NvApp("Game 1", null, 1, false), NvApp("Game 3", null, 3, false)))
        idle()
        assertEquals(listOf("3", "1"), row())
        assertFalse(card(2).exists())
    }

    @Test fun aRemovedPcTakesItsChannelAndCardsAlong() {
        launch(1, 2)
        TvChannelHelper(context).computerRemoved(pc.uuid)
        idle()
        assertTrue(tv.channels.isEmpty())
        assertTrue(tv.programs.isEmpty())
        assertFalse(TvProgramArt.pcDir(context.filesDir, pc.uuid).exists())
    }

    @Test fun nothingIsPublishedWithoutLeanback() {
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, false)
        launch(1)
        assertTrue(tv.channels.isEmpty())
    }

    /** The parts of the system TV provider the row uses: channels and preview programs, a channel's programs going with it. */
    class FakeTvProvider : ContentProvider() {
        val channels = linkedMapOf<Long, ContentValues>()
        val programs = linkedMapOf<Long, ContentValues>()
        private var next = 1L

        override fun onCreate() = true

        private fun table(uri: Uri) = if (uri.pathSegments[0] == "channel") channels else programs

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
            val channel = uri.getQueryParameter("channel")?.toLong()
            val cursor = MatrixCursor(projection)
            table(uri).filter { channel == null || it.value.getAsLong(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID) == channel }.forEach { (id, values) ->
                cursor.addRow(projection!!.map { column ->
                    when (column) {
                        "_id" -> id
                        else -> values.get(column)
                    }
                })
            }
            return cursor
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = next++
            table(uri)[id] = ContentValues(values)
            return ContentUris.withAppendedId(uri, id)
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
            val row = table(uri)[ContentUris.parseId(uri)] ?: return 0
            row.putAll(values)
            return 1
        }

        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int {
            val id = ContentUris.parseId(uri)
            if (table(uri) === channels) programs.values.removeAll { it.getAsLong(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID) == id }
            return if (table(uri).remove(id) != null) 1 else 0
        }

        override fun getType(uri: Uri): String? = null
    }
}
