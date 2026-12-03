package com.tmplayer.data

import com.tmplayer.platform.Credentials
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The viewer's own API ID and hash (HX112): what is accepted, what a new client is given, and that the hash never shows. */
class ApiPairTest {

    private val hash = "0123456789abcdef0123456789abcdef"
    private val other = "fedcba9876543210fedcba9876543210"
    private val builtIn = Credentials(11111, "builtinbuiltinbuiltinbuiltin0000")

    @Test
    fun idAcceptsOnlyAPositiveNumberInAsciiDigits() {
        assertEquals(1234567, ApiPairRules.id("1234567"))
        assertEquals(1234567, ApiPairRules.id("  1234567\n"))
        assertEquals(Int.MAX_VALUE, ApiPairRules.id("2147483647"))
        for (bad in listOf(
            "", " ", "\n", "0", "000", "-5", "+5", "12 34", "12a", "abc", "1e5", "1.0", "1,000",
            "2147483648", "99999999999", "0x1f", "١٢٣", "１２３", "١٢٣", "12 34", "😀",
        )) {
            assertNull("\"$bad\" is not an API ID", ApiPairRules.id(bad))
        }
    }

    @Test
    fun hashAcceptsExactly32HexCharacters() {
        assertEquals(hash, ApiPairRules.hash(hash))
        // Capitals are the same hex digits, kept in lowercase as my.telegram.org shows them.
        assertEquals(hash, ApiPairRules.hash(hash.uppercase()))
        // Typed in two halves on a television, or pasted with spaces around.
        assertEquals(hash, ApiPairRules.hash(hash.take(16) + "\n" + hash.drop(16)))
        assertEquals(hash, ApiPairRules.hash("  $hash  "))
        for (bad in listOf(
            "", " ", hash.dropLast(1), hash + "0", hash.replaceFirst('a', 'g'), hash.replaceFirst('0', 'z'),
            // A dotless i lowercases to an i on its own, and a Turkish capital I to two characters: refused, never guessed at.
            hash.replaceFirst('a', 'İ'), hash.replaceFirst('a', 'ı'),
            hash.replaceFirst('1', '١'), hash.replaceFirst('a', 'ａ'), hash.dropLast(2) + "😀",
            "0x" + hash.drop(2), "-".repeat(32), " ".repeat(40), hash.repeat(200),
        )) {
            assertNull("\"$bad\" is not an API hash", ApiPairRules.hash(bad))
        }
    }

    @Test
    fun aPairIsWholeOrNotAtAll() {
        assertEquals(ApiPairInput.Valid(ApiPair.of(42, hash)!!), ApiPairRules.check("42", hash))
        assertEquals(ApiPairInput.Invalid(idWrong = true, hashWrong = false), ApiPairRules.check("", hash))
        assertEquals(ApiPairInput.Invalid(idWrong = false, hashWrong = true), ApiPairRules.check("42", ""))
        assertEquals(ApiPairInput.Invalid(idWrong = true, hashWrong = true), ApiPairRules.check("x", hash.take(31)))
        assertNull(ApiPair.of(0, hash))
        assertNull(ApiPair.of(-1, hash))
        assertNull(ApiPair.of(42, hash.uppercase()))
        assertNull(ApiPair.of(42, hash.take(31)))
    }

    @Test
    fun theHashNeverPrints() {
        val pair = ApiPair.of(42, hash)!!
        assertFalse(pair.toString().contains(hash))
        assertTrue(pair.toString().contains("42"))
        assertFalse(Credentials(42, hash).toString().contains(hash))
        assertFalse(ApiPairRecord(pair, pair).toString().contains(hash))
        assertFalse(ApiPairStatus(pair, pair).toString().contains(hash))
    }

    @Test
    fun aRecordSurvivesTheDiskAndAHalfPairReadsAsBuiltIn() {
        val pair = ApiPair.of(42, hash)!!
        val record = ApiPairRecord(wanted = pair, bound = null)
        assertEquals(record, ApiPairRecord.decode(record.encode()))
        assertEquals(ApiPairRecord(), ApiPairRecord.decode(null))
        assertEquals(ApiPairRecord(), ApiPairRecord.decode(""))
        // An id without its hash, or with a broken one, is never half used.
        assertEquals(ApiPairRecord(), ApiPairRecord.decode("v=1\nwanted_id=42\n"))
        assertEquals(ApiPairRecord(), ApiPairRecord.decode("v=1\nwanted_id=42\nwanted_hash=${hash.take(31)}\n"))
        assertEquals(ApiPairRecord(), ApiPairRecord.decode("v=1\nwanted_id=x\nwanted_hash=$hash\n"))
        assertEquals(ApiPairRecord(bound = pair), ApiPairRecord.decode("wanted_id=0\nwanted_hash=$hash\nbound_id=42\nbound_hash=$hash"))
    }

    @Test
    fun theParametersTakeTheOwnPairOnlyWhenItIsWholeAndValid() {
        val pair = ApiPair.of(42, hash)!!
        // Nothing set: the built in pair, the same as before this feature.
        assertEquals(builtIn, ApiPairStore.pick(builtIn, ApiPairRecord(), databaseOnDisk = true).credentials)
        assertEquals(builtIn, ApiPairStore.pick(builtIn, ApiPairRecord(), databaseOnDisk = false).credentials)
        // A new database takes the pair asked for, and is bound to it.
        val fresh = ApiPairStore.pick(builtIn, ApiPairRecord(wanted = pair), databaseOnDisk = false)
        assertEquals(Credentials(42, hash), fresh.credentials)
        assertEquals(pair, fresh.own)
        assertEquals(ApiPairRecord(wanted = pair, bound = pair), fresh.record)
        // A database already on the disk keeps the pair it was made with, whatever is asked for.
        val signedIn = ApiPairStore.pick(builtIn, ApiPairRecord(wanted = pair, bound = null), databaseOnDisk = true)
        assertEquals(builtIn, signedIn.credentials)
        assertNull(signedIn.own)
        val back = ApiPairStore.pick(builtIn, ApiPairRecord(wanted = null, bound = pair), databaseOnDisk = true)
        assertEquals(Credentials(42, hash), back.credentials)
        // A half set or broken pair on the disk is read as the built in one.
        for (text in listOf("wanted_id=42\n", "wanted_hash=$hash\n", "wanted_id=42\nwanted_hash=${hash}0\n", "wanted_id=-42\nwanted_hash=$hash\n")) {
            assertEquals(text, builtIn, ApiPairStore.pick(builtIn, ApiPairRecord.decode(text), databaseOnDisk = false).credentials)
        }
    }

    @Test
    fun aChangeWaitsForASignOutAndNeverReplacesASignedInDatabase() {
        assertEquals(ApiPairOutcome.InUse, ApiPairChoice.outcome(TdAuthorization.Ready, pending = false))
        assertEquals(ApiPairOutcome.NeedsSignOut, ApiPairChoice.outcome(TdAuthorization.Ready, pending = true))
        assertEquals(ApiPairOutcome.Restarting, ApiPairChoice.outcome(TdAuthorization.WaitPhoneNumber, pending = true))
        assertEquals(ApiPairOutcome.Restarting, ApiPairChoice.outcome(TdAuthorization.WaitOtherDevice("tg://login?token=x"), pending = true))
        assertEquals(ApiPairOutcome.Restarting, ApiPairChoice.outcome(TdAuthorization.WaitPassword("hint"), pending = true))
        assertEquals(ApiPairOutcome.Restarting, ApiPairChoice.outcome(TdAuthorization.WaitParameters, pending = true))
        for (between in listOf(null, TdAuthorization.LoggingOut, TdAuthorization.Closing, TdAuthorization.Closed, TdAuthorization.Unknown, TdAuthorization.WaitPremiumPurchase)) {
            assertEquals("$between", ApiPairOutcome.Pending, ApiPairChoice.outcome(between, pending = true))
        }
    }

    @Test
    fun theFileIsPerDatabaseAndWrittenWhole() {
        val dir = Files.createTempDirectory("api-pair").toFile()
        try {
            val adopted = ApiPairStore.file(java.io.File(dir, "tdlib"))
            val other = ApiPairStore.file(java.io.File(dir, "tdlib-p4k2q9"))
            assertEquals("tdlib-api-pair.txt", adopted.name)
            assertEquals("tdlib-p4k2q9-api-pair.txt", other.name)
            val pair = ApiPair.of(42, hash)!!
            assertTrue(ApiPairStore.write(adopted, ApiPairRecord(wanted = pair)))
            assertEquals(ApiPairRecord(wanted = pair), ApiPairStore.read(adopted))
            assertEquals(ApiPairRecord(), ApiPairStore.read(other))
            // No temporary copy left beside it.
            assertEquals(listOf(adopted.name), dir.list()!!.toList())
            // Written again over itself, in one step.
            assertTrue(ApiPairStore.write(adopted, ApiPairRecord(wanted = pair, bound = pair)))
            assertEquals(ApiPairRecord(wanted = pair, bound = pair), ApiPairStore.read(adopted))
            assertEquals(listOf(adopted.name), dir.list()!!.toList())
            // Back to the built in pair: nothing is left on the disk.
            assertTrue(ApiPairStore.write(adopted, ApiPairRecord()))
            assertFalse(adopted.exists())
            // A file that is not ours, or too big, reads as built in.
            adopted.writeText("x".repeat(10_000))
            assertEquals(ApiPairRecord(), ApiPairStore.read(adopted))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun theFileIsOwnerOnlyFromTheStart() {
        val dir = Files.createTempDirectory("api-pair-mode").toFile()
        try {
            val file = ApiPairStore.file(java.io.File(dir, "tdlib"))
            assertTrue(ApiPairStore.write(file, ApiPairRecord(wanted = ApiPair.of(42, hash))))
            if ("posix" in java.nio.file.FileSystems.getDefault().supportedFileAttributeViews()) {
                assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
            }
            // The path an Android 6 or 7 takes, with no java.nio.file: locked before the secret goes in, then renamed over.
            val legacy = java.io.File(dir, "legacy" + ApiPairStore.SUFFIX)
            assertTrue(ApiPairStore.writeLegacy(dir, legacy, ApiPairRecord(wanted = ApiPair.of(7, other)).encode().toByteArray()))
            assertEquals(ApiPairRecord(wanted = ApiPair.of(7, other)), ApiPairStore.read(legacy))
            assertTrue(ApiPairStore.writeLegacy(dir, legacy, ApiPairRecord(bound = ApiPair.of(8, other)).encode().toByteArray()))
            assertEquals(ApiPairRecord(bound = ApiPair.of(8, other)), ApiPairStore.read(legacy))
            assertFalse(java.io.File(dir, legacy.name + ".tmp").exists())
            if ("posix" in java.nio.file.FileSystems.getDefault().supportedFileAttributeViews()) {
                assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(legacy.toPath())))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aWipedProfileTakesItsPairWithItAdoptedOrNot() {
        val base = TempPaths()
        try {
            val pair = ApiPair.of(42, hash)!!
            val adopted = AccountDirs.pathsFor(base, Profile(id = "a", folder = null))
            val named = AccountDirs.pathsFor(base, Profile(id = "b", folder = "p4k2q9"))
            for (paths in listOf(adopted, named)) {
                paths.databaseDir.mkdirs()
                assertTrue(ApiPairStore.write(ApiPairStore.file(paths.databaseDir), ApiPairRecord(wanted = pair, bound = pair)))
            }
            AccountDirs.wipe(named)
            assertFalse(ApiPairStore.file(named.databaseDir).exists())
            assertTrue(ApiPairStore.file(adopted.databaseDir).exists())
            AccountDirs.wipe(adopted)
            assertFalse(ApiPairStore.file(adopted.databaseDir).exists())
        } finally {
            base.root.deleteRecursively()
        }
    }

    @Test
    fun forgetAccountDropsThePairUnlessTheSignOutIsHowANewOneIsTakenUp() {
        val dir = Files.createTempDirectory("api-pair-signout").toFile()
        try {
            val pair = ApiPair.of(42, hash)!!
            val newer = ApiPair.of(43, other)!!
            for (database in listOf("tdlib", "tdlib-p4k2q9")) {
                val file = ApiPairStore.file(java.io.File(dir, database))
                // In use, nothing waiting: a plain sign out forgets it.
                ApiPairStore.write(file, ApiPairRecord(wanted = pair, bound = pair))
                ApiPairStore.afterSignOut(file)
                assertFalse(database, file.exists())
                // A new pair asked for while signed in: the sign out is what applies it, so it stays.
                ApiPairStore.write(file, ApiPairRecord(wanted = newer, bound = pair))
                ApiPairStore.afterSignOut(file)
                assertEquals(database, ApiPairRecord(wanted = newer), ApiPairStore.read(file))
                // And the next new database takes it.
                assertEquals(Credentials(43, other), ApiPairStore.pick(builtIn, ApiPairStore.read(file), databaseOnDisk = false).credentials)
                // Back to the built in one, asked for while signed in: nothing of the old pair is left after the sign out.
                ApiPairStore.write(file, ApiPairRecord(wanted = null, bound = pair))
                ApiPairStore.afterSignOut(file)
                assertFalse(database, file.exists())
                assertEquals(builtIn, ApiPairStore.pick(builtIn, ApiPairStore.read(file), databaseOnDisk = false).credentials)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun logsAndCrashReportsLoseAnyHash() {
        val line = "setTdlibParameters api_id=42 api_hash=$hash done"
        val scrubbed = LogScrubber().scrub(line)
        assertFalse(scrubbed, scrubbed.contains(hash))
        assertTrue(scrubbed, scrubbed.contains(ApiSecretScrub.MARK))
        assertFalse(LogScrubber().scrub(hash.uppercase()).contains(hash.uppercase()))
        val crash = CrashReportScrubber.redact("failed with $hash")
        assertFalse(crash, crash.contains(hash))
        // Longer or shorter hex runs are not a hash: a 64 character digest and a short id stay.
        val digest = hash + other
        assertEquals(digest, ApiSecretScrub.scrub(digest))
        assertEquals("abc123", ApiSecretScrub.scrub("abc123"))
        assertEquals("[secret]:[secret]", ApiSecretScrub.scrub("$hash:$other"))
        assertNotNull(ApiSecretScrub.scrub(""))
    }
}
