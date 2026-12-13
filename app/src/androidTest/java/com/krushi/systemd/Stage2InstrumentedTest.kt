package com.krushi.systemd

import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.Telephony
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krushi.systemd.apps.AlwaysAllowedApps
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.data.repository.LockInRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Stage2InstrumentedTest {

    private lateinit var db: LockInDatabase
    private lateinit var repository: LockInRepository
    private var currentDate = "2026-12-13"

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LockInRepository(db) { currentDate }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun tasksSupportAddEditToggleSessionDeleteAndNextDayCarryOver() = runBlocking {
        repository.ensureDefaults()

        val id1 = repository.addTask("Math Problem Set 4", selectForSession = true)
        val id2 = repository.addTask("Physics Lab", selectForSession = false)
        assertNotNull(id1)
        assertNotNull(id2)

        assertTrue(repository.editTaskTitle(id2!!, "Physics Lab Writeup"))
        repository.toggleTaskDone(id1!!)

        val todayTasks = repository.observeTodayTasks(currentDate).first()
        assertEquals(2, todayTasks.size)
        assertEquals("Physics Lab Writeup", todayTasks.first { it.id == id2 }.title)
        assertTrue(todayTasks.first { it.id == id1 }.isDone)

        // Advance to next day: completed task from yesterday drops off; unfinished remains
        currentDate = "2026-12-14"
        val nextDayTasks = repository.observeTodayTasks(currentDate).first()
        assertEquals(listOf(id2), nextDayTasks.map { it.id })

        repository.deleteTask(id2)
        assertTrue(repository.observeTodayTasks(currentDate).first().isEmpty())
    }

    @Test
    fun blacklistAndWhitelistPreserveModeRulesAndHandleFutureApps() = runBlocking {
        repository.ensureDefaults()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alwaysAllowed = AlwaysAllowedApps.resolvePermanent(context)

        // Blacklist mode starts allowed
        assertEquals(RuleMode.BLACKLIST, repository.observeSettings().first().ruleMode)
        assertFalse(repository.isPackageBlocked("com.instagram.android", alwaysAllowed))

        // Block Instagram in Blacklist mode
        assertTrue(
            repository.setAppBlocked(
                packageName = "com.instagram.android",
                appName = "Instagram",
                blocked = true,
                alwaysAllowedPackages = alwaysAllowed
            )
        )
        assertTrue(repository.isPackageBlocked("com.instagram.android", alwaysAllowed))

        // Switch to Whitelist mode: every app starts blocked, including unseen/future apps
        assertTrue(repository.setRuleMode(RuleMode.WHITELIST))
        assertTrue(repository.isPackageBlocked("com.instagram.android", alwaysAllowed))
        assertTrue(repository.isPackageBlocked("com.future.installed.app", alwaysAllowed))

        // Whitelist (turn OFF) Classroom
        assertTrue(
            repository.setAppBlocked(
                packageName = "com.classroom.app",
                appName = "Classroom",
                blocked = false,
                alwaysAllowedPackages = alwaysAllowed
            )
        )
        assertFalse(repository.isPackageBlocked("com.classroom.app", alwaysAllowed))
        assertTrue(repository.isPackageBlocked("com.future.installed.app", alwaysAllowed))

        // Switching back to Blacklist restores previous Blacklist state
        assertTrue(repository.setRuleMode(RuleMode.BLACKLIST))
        assertTrue(repository.isPackageBlocked("com.instagram.android", alwaysAllowed))
        assertFalse(repository.isPackageBlocked("com.classroom.app", alwaysAllowed))
        assertFalse(repository.isPackageBlocked("com.future.installed.app", alwaysAllowed))
    }

    @Test
    fun alwaysAllowedIncludesAndroidSettingsAndDefaultSmsOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alwaysAllowed = AlwaysAllowedApps.resolvePermanent(context)

        assertTrue(alwaysAllowed.contains(context.packageName))

        val settingsPkg = context.packageManager
            .resolveActivity(Intent(Settings.ACTION_SETTINGS), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
        if (settingsPkg != null) {
            assertTrue("Expected Android Settings ($settingsPkg) in alwaysAllowed", alwaysAllowed.contains(settingsPkg))
            assertFalse(repository.isPackageBlocked(settingsPkg, alwaysAllowed))
        }

        val defaultSmsPkg = Telephony.Sms.getDefaultSmsPackage(context)
        if (defaultSmsPkg != null) {
            assertTrue("Expected default SMS ($defaultSmsPkg) in alwaysAllowed", alwaysAllowed.contains(defaultSmsPkg))
            assertFalse(repository.isPackageBlocked(defaultSmsPkg, alwaysAllowed))
        }
    }
}
