package moe.https.syncthing.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupHomeTransactionTest {
    @Test
    fun applyReplacesHomeAndDeletesPreviousBackupOnSuccess() {
        withTempWorkspace { workspace ->
            val home = File(workspace, "home").apply {
                mkdirs()
                File(this, "config.xml").writeText("old-config")
            }
            val staged = File(workspace, "staged").apply {
                mkdirs()
                File(this, "config.xml").writeText("new-config")
            }
            val previous = File(workspace, "previous")
            var applied = false
            var rolledBack = false

            BackupHomeTransaction(home, staged, previous, ::atomicMove).apply(
                applyChanges = { applied = true },
                rollbackChanges = { rolledBack = true },
            )

            assertTrue(applied)
            assertFalse(rolledBack)
            assertEquals("new-config", File(home, "config.xml").readText())
            assertFalse(previous.exists())
        }
    }

    @Test
    fun applyRollsBackHomeAndSettingsWhenApplyChangesFails() {
        withTempWorkspace { workspace ->
            val home = File(workspace, "home").apply {
                mkdirs()
                File(this, "config.xml").writeText("old-config")
            }
            val staged = File(workspace, "staged").apply {
                mkdirs()
                File(this, "config.xml").writeText("new-config")
            }
            val previous = File(workspace, "previous")
            var rolledBack = false

            val error = assertFailsWith<LocalizedIOException> {
                BackupHomeTransaction(home, staged, previous, ::atomicMove).apply(
                    applyChanges = { throw IOException("settings-write-failed") },
                    rollbackChanges = { rolledBack = true },
                )
            }

            assertTrue(rolledBack)
            assertEquals("old-config", File(home, "config.xml").readText())
            assertFalse(previous.exists())
            assertEquals("settings-write-failed", error.cause?.message)
            assertTrue(error.message.orEmpty().contains(CoreMessage(CoreMessageKey.BACKUP_ORIGINAL_RESTORED).diagnostic()))
        }
    }

    @Test
    fun applyKeepsOriginalHomeUntouchedWhenInitialMoveFails() {
        withTempWorkspace { workspace ->
            val home = File(workspace, "home").apply {
                mkdirs()
                File(this, "config.xml").writeText("old-config")
            }
            val staged = File(workspace, "staged").apply {
                mkdirs()
                File(this, "config.xml").writeText("new-config")
            }
            val previous = File(workspace, "previous")
            var rolledBack = false

            val error = assertFailsWith<LocalizedIOException> {
                BackupHomeTransaction(
                    homeDirectory = home,
                    stagedHome = staged,
                    previousHome = previous,
                    moveDirectory = { _, _ -> throw IOException("move-denied") },
                ).apply(
                    applyChanges = { error("should not run") },
                    rollbackChanges = { rolledBack = true },
                )
            }

            assertFalse(rolledBack)
            assertEquals("old-config", File(home, "config.xml").readText())
            assertEquals("move-denied", error.cause?.message)
            assertTrue(error.message.orEmpty().contains(CoreMessage(CoreMessageKey.BACKUP_ORIGINAL_UNCHANGED).diagnostic()))
        }
    }

    @Test
    fun applyReportsRetainedOriginalWhenRollbackRestoreFails() {
        withTempWorkspace { workspace ->
            val home = File(workspace, "home").apply {
                mkdirs()
                File(this, "config.xml").writeText("old-config")
            }
            val staged = File(workspace, "staged").apply {
                mkdirs()
                File(this, "config.xml").writeText("new-config")
            }
            val previous = File(workspace, "previous")

            val error = assertFailsWith<LocalizedIOException> {
                BackupHomeTransaction(
                    homeDirectory = home,
                    stagedHome = staged,
                    previousHome = previous,
                    moveDirectory = { from, to ->
                        if (from == previous && to == home) {
                            throw IOException("restore-move-failed")
                        }
                        atomicMove(from, to)
                    },
                ).apply(
                    applyChanges = { throw IOException("apply-failed") },
                    rollbackChanges = {},
                )
            }

            assertTrue(previous.exists())
            assertEquals("old-config", File(previous, "config.xml").readText())
            assertEquals("apply-failed", error.cause?.message)
            assertTrue(error.suppressedExceptions.any { it.message == "restore-move-failed" })
            assertTrue(
                error.message.orEmpty().contains(
                    CoreMessage(CoreMessageKey.BACKUP_RECOVERY_INCOMPLETE_ORIGINAL_RETAINED, previous.path).diagnostic(),
                ),
            )
        }
    }

    private fun atomicMove(source: File, target: File) {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    private fun withTempWorkspace(block: (File) -> Unit) {
        val directory = Files.createTempDirectory("backup-home-tx-test").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }
}
