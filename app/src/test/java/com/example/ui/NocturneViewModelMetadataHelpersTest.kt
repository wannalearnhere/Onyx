package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.NocturnePrefs
import com.example.model.NewTagPeriod
import com.example.model.VaultMediaEntry
import com.example.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NocturneViewModelMetadataHelpersTest {

    private fun video(
        id: Long,
        uri: Uri,
        title: String,
        durationMs: Long = 1_000L
    ) = VideoItem(
        id = id,
        uri = uri,
        title = title,
        displayName = "clip.mp4",
        durationMs = durationMs,
        sizeBytes = 1_000L,
        dateAddedSec = 100L,
        dateModifiedSec = 100L,
        width = 1920,
        height = 1080,
        frameRate = 60f,
        bucketId = "movies",
        bucketName = "Movies",
        path = "/storage/emulated/0/Movies/clip.mp4"
    )

    @Test
    fun `hydrateSavedMetadata reapplies progress, custom titles and new-tag threshold`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = NocturnePrefs(app)
        val savedUri = Uri.parse("content://media/external/video/media/hydrate_saved")
        val explicitUri = Uri.parse("content://media/external/video/media/hydrate_explicit")
        val plainUri = Uri.parse("content://media/external/video/media/hydrate_plain")

        prefs.globalSettings = prefs.globalSettings.copy(newTagPeriod = NewTagPeriod.DAYS_30)
        prefs.setCustomVideoTitle(savedUri.toString(), "Custom Title")
        prefs.saveVideoProgress(
            uri = savedUri,
            title = "Custom Title",
            folderName = "Movies",
            positionMs = 12_345L,
            durationMs = 90_000L,
            incrementPlayCount = true
        )
        prefs.saveVideoProgress(
            uri = explicitUri,
            title = "Explicit Clip",
            folderName = "Movies",
            positionMs = 0L,
            durationMs = 50_000L
        )
        prefs.setExplicitWatched(explicitUri, true)

        val vm = NocturneViewModel(app, isExternalPlayerOnly = true)
        try {
            val hydrated = vm.hydrateSavedMetadata(
                listOf(
                    video(1L, savedUri, "Original Title", durationMs = 1_000L),
                    video(2L, explicitUri, "Explicit Clip", durationMs = 1_000L),
                    video(3L, plainUri, "Plain Clip", durationMs = 2_000L)
                )
            )

            val saved = hydrated[0]
            assertEquals("Custom Title", saved.title)
            assertEquals(12_345L, saved.lastPositionMs)
            assertEquals(90_000L, saved.durationMs)
            assertEquals(1, saved.watchCount)
            assertTrue(saved.lastPlayedTimestamp > 0L)
            assertNull(saved.explicitWatched)
            assertEquals(NewTagPeriod.DAYS_30.durationSeconds, saved.newThresholdSeconds)

            val explicit = hydrated[1]
            assertEquals("Explicit Clip", explicit.title)
            assertEquals(50_000L, explicit.lastPositionMs)
            assertEquals(true, explicit.explicitWatched)
            assertEquals(NewTagPeriod.DAYS_30.durationSeconds, explicit.newThresholdSeconds)

            val plain = hydrated[2]
            assertEquals("Plain Clip", plain.title)
            assertEquals(0L, plain.lastPositionMs)
            assertEquals(2_000L, plain.durationMs)
            assertEquals(0, plain.watchCount)
            assertEquals(0L, plain.lastPlayedTimestamp)
            assertNull(plain.explicitWatched)
            assertEquals(NewTagPeriod.DAYS_30.durationSeconds, plain.newThresholdSeconds)
        } finally {
            vm.playerEngine.release()
        }
    }

    @Test
    fun `collectSnapshotPrivateUris includes vault entries, locked and deleted URIs`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = NocturnePrefs(app)
        val lockedUri = "content://media/external/video/media/private_locked"
        val deletedUri = "content://media/external/video/media/private_deleted"
        val publicUri = "content://media/external/video/media/private_public"
        val entry = VaultMediaEntry(
            originalUriString = "content://media/external/video/media/private_vault_original",
            originalFileName = "vault.mp4",
            originalPath = "/storage/emulated/0/Movies/vault.mp4",
            originalBucketId = "movies",
            originalBucketName = "Movies",
            vaultFilePath = "/data/user/0/com.example/files/.onyx_vault/vault.mp4",
            title = "Vault Clip",
            durationMs = 1_000L,
            sizeBytes = 2_000L,
            width = 1920,
            height = 1080,
            dateAddedSec = 100L
        )

        prefs.lockedVaultUris = setOf(lockedUri)
        prefs.deletedVideoUris = setOf(deletedUri)
        prefs.addVaultMediaEntry(entry)

        val vm = NocturneViewModel(app, isExternalPlayerOnly = true)
        try {
            val privateUris = vm.collectSnapshotPrivateUris()

            assertTrue(entry.originalUriString in privateUris)
            assertTrue(entry.originalPath in privateUris)
            assertTrue(entry.vaultFilePath in privateUris)
            assertTrue(lockedUri in privateUris)
            assertTrue(deletedUri in privateUris)
            assertFalse(publicUri in privateUris)
        } finally {
            prefs.removeVaultMediaEntry(entry.originalUriString)
            vm.playerEngine.release()
        }
    }
}
