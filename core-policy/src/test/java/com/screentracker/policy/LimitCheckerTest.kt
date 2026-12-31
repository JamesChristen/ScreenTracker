package com.screentracker.policy

import androidx.room.Room
import com.screentracker.data.AppEntity
import com.screentracker.data.AppGroupEntity
import com.screentracker.data.DayBoundary
import com.screentracker.data.IngestStateEntity
import com.screentracker.data.PolicyEntity
import com.screentracker.data.PolicyTarget
import com.screentracker.data.ScreenTrackerDatabase
import com.screentracker.data.SessionEntity
import com.screentracker.data.Settings
import com.screentracker.data.inForce
import com.screentracker.data.pending
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LimitCheckerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, ScreenTrackerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = Settings(context)
    private val checker = LimitChecker(db, settings)
    private val policies = PolicyRepository(db, settings)
    private val boundary = DayBoundary(Settings.DEFAULT_DAY_START_HOUR)
    private val today = boundary.today()
    private val start = boundary.startOf(today)

    /** Fixed at noon of the usage day, so the test doesn't depend on when it runs. */
    private val now = start + 8 * HOUR

    @Before fun setUp() = runBlocking {
        settings.setTotalLimitPausedUntil(0L)
        val work = db.groups().upsert(AppGroupEntity(name = "Work", excluded = true))
        db.apps().insertIfMissing(
            listOf(
                AppEntity("video", "Video"), AppEntity("chat", "Chat"),
                AppEntity("maps", "Maps", excluded = true), AppEntity("mail", "Mail", groupId = work),
                AppEntity("popup", "Popup", isSystem = true),
            )
        )
        use("video", 0, 40)
        use("chat", 60, 20)
        use("maps", 120, 50)
        use("mail", 180, 50)
        use("popup", 240, 50)
        use("video", -120, 60) // yesterday
    }

    @After fun tearDown() = db.close()

    private suspend fun use(pkg: String, fromMin: Int, minutes: Int) = db.sessions().insertAll(
        listOf(SessionEntity(deviceId = "d", packageName = pkg, startMs = start + fromMin * MIN, endMs = start + (fromMin + minutes) * MIN))
    )

    private suspend fun check(pkg: String, includeTotal: Boolean = true) = checker.check(pkg, includeTotal, now)

    @Test fun onlyAppsUnderALimitAreLimited() = runBlocking {
        suspend fun limited() = listOf("video", "chat", "maps", "mail", "popup").filter { checker.isLimited(it, now) }
        assertEquals(emptyList<String>(), limited())
        policies.setDailyLimit(PolicyTarget.APP, "video", 60)
        policies.setDailyLimit(PolicyTarget.GROUP, db.apps().get("mail")!!.groupId.toString(), 60)
        assertEquals(listOf("video", "mail"), limited())
        policies.setTotalLimit(180)
        assertEquals(listOf("video", "chat", "mail"), limited())
        // A paused total limit still has to be watched for the end of the pause.
        settings.setTotalLimitPausedUntil(now + HOUR)
        assertEquals(listOf("video", "chat", "mail"), limited())
    }

    @Test fun totalCountsOnlyCountedAppsToday() = runBlocking {
        policies.setTotalLimit(90)
        val status = check("video").status!!
        assertTrue(status.isTotal)
        assertEquals(60 * MIN, status.usedMs)
        assertEquals(30 * MIN, status.remainingMs)
    }

    @Test fun reachedTotalPausesCountedAppsOnly() = runBlocking {
        policies.setTotalLimit(60)
        assertTrue(check("video").status!!.isBlocked)
        assertTrue(check("never seen").status!!.isBlocked)
        listOf("maps", "mail", "popup").forEach { assertNull(it, check(it).status) }
        assertNull(check("video", includeTotal = false).status)
    }

    @Test fun openSessionCountsUnlessExcluded() = runBlocking {
        policies.setTotalLimit(90)
        db.ingestState().set(IngestStateEntity(lastEventMs = now, openPackage = "chat", openSinceMs = now - 10 * MIN))
        assertEquals(70 * MIN, check("video").status!!.usedMs)
        db.ingestState().set(IngestStateEntity(lastEventMs = now, openPackage = "maps", openSinceMs = now - 10 * MIN))
        assertEquals(60 * MIN, check("video").status!!.usedMs)
    }

    @Test fun pauseLiftsOnlyTheTotalLimit() = runBlocking {
        policies.setTotalLimit(60)
        policies.setDailyLimit(PolicyTarget.APP, "chat", 20)
        settings.setTotalLimitPausedUntil(now + 15 * MIN)
        assertEquals(LimitCheck(null, now + 15 * MIN), check("video"))
        val chat = check("chat")
        assertTrue(chat.status!!.isBlocked)
        assertFalse(chat.status!!.isTotal)
        settings.setTotalLimitPausedUntil(now)
        assertTrue(check("video").status!!.isBlocked)
    }

    @Test fun ownLimitWinsWhenBothAreReached() = runBlocking {
        policies.setTotalLimit(60)
        policies.setDailyLimit(PolicyTarget.APP, "chat", 20)
        assertFalse(check("chat").status!!.isTotal)
    }

    @Test fun newestSavedLimitWins() = runBlocking {
        val day = today.toString()
        val tomorrow = today.plusDays(1).toString()
        suspend fun active(on: String) = db.policies().activeOn(on).map { it.dailyLimitMinutes }
        suspend fun all() = policies.all.first()

        policies.setTotalLimit(60)
        policies.setTotalLimit(90) // looser: from tomorrow
        assertEquals(listOf(60), active(day))
        assertEquals(listOf(90), active(tomorrow))
        assertEquals(90, all().pending(PolicyTarget.TOTAL, PolicyEntity.TOTAL_ID, day)?.dailyLimitMinutes)

        policies.setTotalLimit(null) // changed my mind: off from tomorrow
        assertEquals(listOf(null), active(tomorrow))

        policies.setTotalLimit(30) // stricter: now, and it replaces the pending change
        assertEquals(listOf(30), active(day))
        assertEquals(listOf(30), active(tomorrow))
        assertEquals(30, all().inForce(PolicyTarget.TOTAL, PolicyEntity.TOTAL_ID, day)?.dailyLimitMinutes)
        assertNull(all().pending(PolicyTarget.TOTAL, PolicyEntity.TOTAL_ID, day))
    }

    @Test fun excludedViewHasTheRest() = runBlocking {
        suspend fun apps(excluded: Boolean, hideSystem: Boolean = true) =
            db.sessions().usageForDayOnce(start, now, hideSystem, excluded).map { it.packageName }.toSet()
        assertEquals(setOf("video", "chat"), apps(excluded = false))
        assertEquals(setOf("maps", "mail"), apps(excluded = true))
        assertEquals(setOf("video", "chat", "popup"), apps(excluded = false, hideSystem = false))
    }

    private companion object {
        const val MIN = 60_000L
        const val HOUR = 60 * MIN
    }
}
