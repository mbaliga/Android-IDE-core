package dev.fonebrew.backup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.backup.CopyEvery
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Copies that save themselves, into a real folder of another app under Android's own access rules. The
 * folder picker and the wait for the scheduler aren't tried here; both are Android's.
 */
@RunWith(AndroidJUnit4::class)
class CopiesByItselfOnAndroidTest {
    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private val copies get() = (app as FonebrewApp).container.copiesByItself
    private val tree = DocumentsContract.buildTreeDocumentUri("dev.fonebrew.test.folder", SomeFolder.ROOT)

    private fun folder(give: Boolean) {
        val done = CountDownLatch(1)
        val ask = Intent().setClassName(InstrumentationRegistry.getInstrumentation().context.packageName, SomeFolderKeys::class.java.name)
            .putExtra("tree", tree.toString()).putExtra("to", app.packageName).putExtra("give", give)
        val answer = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { if (resultCode == 1) done.countDown() }
        }
        app.sendOrderedBroadcast(ask, null, answer, Handler(Looper.getMainLooper()), 0, null, null)
        assertTrue("the folder's owner answered", done.await(20, TimeUnit.SECONDS))
    }

    private fun pick(): Boolean {
        folder(give = true)
        return copies.chooseFolder(tree, CopyEvery.DAY)
    }

    private fun inFolder(): Map<String, Long> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, SomeFolder.ROOT)
        val names = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_SIZE)
        return app.contentResolver.query(children, names, null, null, null)!!.use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1)) }
        }
    }

    @After fun off() = copies.turnOff()

    @Test
    fun theyLandInTheFolderAndOnlyTheLastThreeStay() = runBlocking {
        assertTrue("the folder is kept", pick())
        assertEquals("Copies", copies.kept.value.folderName)
        val before = inFolder().size

        repeat(4) { copies.save(now = true) }
        assertEquals(null, copies.kept.value.failure)
        val there = inFolder()
        assertEquals("$there", before + 3, there.size)
        assertTrue("$there", there.values.all { it > 0 })
        copies.save()
        assertEquals("not due yet, so nothing new", there, inFolder())
    }

    @Test
    fun aFolderThatIsGoneIsSaidAndNotForgotten() = runBlocking {
        assertTrue(pick())
        folder(give = false)
        copies.save(now = true)
        val kept = copies.kept.value
        assertTrue("${kept.failure}", kept.failure!!.startsWith("that folder can't be reached"))
        assertEquals("still on, so it tries again", CopyEvery.DAY, kept.every)
        assertFalse(copies.kept.value.lastAt > 0)
    }
}
