package dev.androidkin

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.androidkin.queue.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JobsTest {
    @Test
    fun waitingRowsReleaseSlotAndDestinationIsSnapshotted() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val path = "queue-test-" + System.nanoTime()
        fun open() = Room.databaseBuilder(ctx, QueueDatabase::class.java, path).build()
        try {
            val db = open()
            try {
                val dao = db.jobs()
                val a =
                    Job(
                        key = "a",
                        title = "First",
                        console = "psp",
                        source = "https://example.org/a",
                        folder = "one",
                        release = "Base game",
                        parts = "[]",
                    )
                val id = dao.enqueue(a)
                assertEquals(id, dao.enqueue(a.copy(folder = "two")))
                assertEquals("one", dao.get(id)!!.folder)
                assertEquals(id, dao.claimNext()!!.id)
                val b = dao.enqueue(a.copy(key = "b", title = "Next"))
                assertNull(dao.claimNext())
                dao.stage(id, Stage.HOST, "Open host")
                assertEquals(b, dao.claimNext()!!.id)
            } finally {
                db.close()
            }
            val again = open()
            try {
                assertEquals(2, again.jobs().list().size)
                again.jobs().recover()
                assertEquals(Stage.HOST, again.jobs().byKey("a")!!.stage)
                assertEquals("b", again.jobs().claimNext()!!.key)
            } finally {
                again.close()
            }
        } finally {
            ctx.deleteDatabase(path)
        }
    }
}
