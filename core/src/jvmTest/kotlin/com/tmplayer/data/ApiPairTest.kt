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
    fun aTelevisionHalfIsExactly16HexCharacters() {
        assertTrue(ApiPairRules.isHashHalf(hash.take(16)))
        assertTrue(ApiPairRules.isHashHalf(hash.drop(16).uppercase()))
        for (bad in listOf("", hash.take(15), hash.take(17), hash, hash.take(15) + "g", hash.take(15) + " ", " " + hash.take(15), "١" + hash.take(15))) {
            assertFalse("\"$bad\" is not half a hash", ApiPairRules.isHashHalf(bad))
        }
        // The boxes keep 16 each: a 24 character first box (the old limit) is never kept.
        assertEquals(hash.take(10) to null, ApiPairRules.firstHalf(hash.take(10)))
        assertEquals(hash.take(16) to null, ApiPairRules.firstHalf(hash.take(16)))
        assertEquals(hash.take(16) to hash.drop(16).take(8), ApiPairRules.firstHalf(hash.take(24)))
        // A whole hash pasted into the first box fills both, spaces dropped, nothing past 32 kept.
        assertEquals(hash.take(16) to hash.drop(16), ApiPairRules.firstHalf(hash))
        assertEquals(hash.take(16) to hash.drop(16), ApiPairRules.firstHalf(" ${hash.take(16)} ${hash.drop(16)}ff\n"))
        assertEquals(hash.drop(16), ApiPairRules.secondHalf(hash.drop(16) + "abc"))
        assertEquals("ab", ApiPairRules.secondHalf(" a b "))
        assertEquals("", ApiPairRules.firstHalf("").first)
        assertEquals(16, ApiPairRules.firstHalf("x".repeat(100_000)).first.length)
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
    fun aRecordSurvivesTheDiskAndDamageIsNeverTheBuiltInPair() {
        val pair = ApiPair.of(42, hash)!!
        val newer = ApiPair.of(43, other)!!
        for (record in listOf(ApiPairRecord(wanted = pair), ApiPairRecord(bound = pair), ApiPairRecord(pair, newer), ApiPairRecord())) {
            assertEquals(record, ApiPairRecord.parse(record.encode()))
            assertEquals(record, ApiPairRecord.parse(record.encode().replace("\n", "\r\n")))
        }
        val whole = ApiPairRecord(pair, newer).encode()
        val damaged = listOf(
            // Empty, blank, oversized.
            "", "\n", " ", "v=1\n" + "\n".repeat(ApiPairRecord.MAX_TEXT),
            // Cut short: every prefix of a whole file that ends inside a line or drops one of a pair.
            whole.dropLast(2), whole.substring(0, whole.indexOf("wanted_hash")), whole.dropLast(whole.length - whole.indexOf("bound_hash")),
            // Binary.
            "\u0000\u0001\u0002", "v=1\n\u0000wanted_id=42", String(ByteArray(64) { (it * 7).toByte() }, Charsets.ISO_8859_1),
            // Wrong keys, a version it does not know, no version.
            "v=1\nwanted_id=42\nwanted_hash=$hash\nextra=1\n", "v=2\nwanted_id=42\nwanted_hash=$hash\n",
            "wanted_id=42\nwanted_hash=$hash\n", "v=1\nWANTED_ID=42\nwanted_hash=$hash\n", "v=1\n wanted_id=42\nwanted_hash=$hash\n",
            "v=1\njunk\n",
            // A key twice, even with the same value.
            "v=1\nwanted_id=42\nwanted_hash=$hash\nwanted_id=42\n", "v=1\nv=1\n",
            "v=1\nbound_id=42\nbound_hash=$hash\nbound_hash=$other\n",
            // Half a pair, or a broken half.
            "v=1\nwanted_id=42\n", "v=1\nwanted_hash=$hash\n", "v=1\nwanted_id=42\nwanted_hash=${hash.take(31)}\n",
            "v=1\nwanted_id=x\nwanted_hash=$hash\n", "v=1\nwanted_id=0\nwanted_hash=$hash\n", "v=1\nwanted_id=-42\nwanted_hash=$hash\n",
            "v=1\nwanted_id=42\nwanted_hash=${hash.uppercase()}\n", "v=1\nwanted_id=99999999999\nwanted_hash=$hash\n",
            "v=1\nwanted_id=\nwanted_hash=$hash\n",
        )
        for (text in damaged) {
            assertNull(text.take(80), ApiPairRecord.parse(text))
        }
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
            // A file that is not ours, or too big, is damaged, never the built in pair.
            adopted.writeText("x".repeat(10_000))
            assertNull(ApiPairStore.read(adopted))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aDamagedFileStartsNothingAndAMissingOneIsTheBuiltInPair() {
        val dir = Files.createTempDirectory("api-pair-damaged").toFile()
        try {
            val file = ApiPairStore.file(java.io.File(dir, "tdlib"))
            // No file: the built in pair, as before this feature, over a database on the disk or a new one.
            for (onDisk in listOf(true, false)) {
                val start = ApiPairStore.forClient(file, builtIn, onDisk)
                assertEquals(builtIn, (start as ApiPairStart.Start).pick.credentials)
            }
            val whole = ApiPairRecord(wanted = ApiPair.of(42, hash), bound = ApiPair.of(42, hash)).encode()
            val garbage = listOf(
                ByteArray(0), "x".repeat(10_000).toByteArray(), whole.dropLast(5).toByteArray(), ByteArray(300) { (it * 31).toByte() },
                "v=1\nwanted_id=42\nwanted_hash=$hash\nsomething=1\n".toByteArray(), (whole + "bound_id=42\n").toByteArray(),
            )
            for (bytes in garbage) {
                file.writeBytes(bytes)
                assertNull(ApiPairStore.read(file))
                for (onDisk in listOf(true, false)) {
                    assertEquals(ApiPairStart.Damaged, ApiPairStore.forClient(file, builtIn, onDisk))
                }
                // Nothing rewrote or removed it: the damage stays until the viewer decides.
                assertTrue(file.readBytes().contentEquals(bytes))
                // A change sees the damage (null) and replaces it whole.
                val repaired = ApiPairStore.change(file) { before ->
                    assertNull(before)
                    ApiPairRecord(wanted = ApiPair.of(7, other), bound = ApiPair.of(7, other))
                }
                assertEquals(ApiPairRecord(wanted = ApiPair.of(7, other), bound = ApiPair.of(7, other)), ApiPairStore.read(file))
                assertEquals(repaired, ApiPairStore.read(file))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aNewDatabaseWhosePairCannotBeSavedDoesNotStart() {
        val dir = Files.createTempDirectory("api-pair-unsaved").toFile()
        try {
            val file = ApiPairStore.file(java.io.File(dir, "tdlib"))
            val pair = ApiPair.of(42, hash)!!
            assertTrue(ApiPairStore.write(file, ApiPairRecord(wanted = pair)))
            // The disk refuses the write: here the temporary copy's place is a folder that cannot be removed.
            val blocker = java.io.File(dir, file.name + ".tmp")
            assertTrue(blocker.mkdir())
            java.io.File(blocker, "keep").writeText("x")
            for (sdk in listOf(null, 23)) {
                ApiPairStore.androidSdk = sdk
                try {
                    assertEquals("$sdk", ApiPairStart.Unsaved, ApiPairStore.forClient(file, builtIn, databaseOnDisk = false))
                    // The record is as it was: nothing says the new database is bound to the own pair.
                    assertEquals(ApiPairRecord(wanted = pair), ApiPairStore.read(file))
                    assertNull(ApiPairStore.change(file) { it!!.copy(bound = pair) })
                } finally {
                    ApiPairStore.androidSdk = null
                }
            }
            // A database on the disk needs no write, so it starts with the pair it was made with.
            assertEquals(builtIn, (ApiPairStore.forClient(file, builtIn, databaseOnDisk = true) as ApiPairStart.Start).pick.credentials)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun theSignInAndTheScreenNeverLoseEachOthersChange() {
        val dir = Files.createTempDirectory("api-pair-race").toFile()
        try {
            val file = ApiPairStore.file(java.io.File(dir, "tdlib"))
            // Each change counts one up in the bound id: a lost update would leave the count short.
            val threads = List(4) {
                Thread {
                    repeat(40) {
                        ApiPairStore.change(file) { record ->
                            val next = ApiPair.of((record?.bound?.id ?: 0) + 1, hash)
                            ApiPairRecord(wanted = record?.wanted, bound = next)
                        }
                        ApiPairStore.forClient(file, builtIn, databaseOnDisk = true)
                    }
                }
            }
            threads.forEach(Thread::start)
            threads.forEach(Thread::join)
            assertEquals(160, ApiPairStore.read(file)?.bound?.id)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aTemporaryCopyAKilledProcessLeftIsSweptAndForgotten() {
        val dir = Files.createTempDirectory("api-pair-temps").toFile()
        try {
            val file = ApiPairStore.file(java.io.File(dir, "tdlib"))
            val otherFile = ApiPairStore.file(java.io.File(dir, "tdlib-p4k2q9"))
            val left = listOf(file.name + ".tmp", file.name + "8312745.tmp", otherFile.name + ".tmp")
            for (name in left) java.io.File(dir, name).writeText(hash)
            java.io.File(dir, "unrelated.tmp").writeText("x")
            // The first use of the folder sweeps every pair's leftover, and nothing else.
            assertEquals(ApiPairRecord(), ApiPairStore.read(file))
            assertEquals(listOf("unrelated.tmp"), dir.list()!!.sorted())
            // The write's own copy has a fixed name and is gone once the file is in place.
            assertTrue(ApiPairStore.write(file, ApiPairRecord(wanted = ApiPair.of(42, hash))))
            assertEquals(listOf(file.name, "unrelated.tmp"), dir.list()!!.sorted())
            // Forgetting a database takes its leftovers too, not another profile's.
            java.io.File(dir, file.name + ".tmp").writeText(hash)
            java.io.File(dir, otherFile.name + ".tmp").writeText(hash)
            ApiPairStore.forget(java.io.File(dir, "tdlib"))
            assertEquals(listOf(otherFile.name + ".tmp", "unrelated.tmp"), dir.list()!!.sorted())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun androidBelow8TakesThePlainFileCalls() {
        assertEquals(ApiPairStore.Writer.Legacy, ApiPairStore.writerFor(23))
        assertEquals(ApiPairStore.Writer.Legacy, ApiPairStore.writerFor(25))
        assertEquals(ApiPairStore.Writer.Nio, ApiPairStore.writerFor(26))
        assertEquals(ApiPairStore.Writer.Nio, ApiPairStore.writerFor(35))
        // Not Android: the desktop's JVM has java.nio.file of its own.
        assertEquals(ApiPairStore.Writer.Nio, ApiPairStore.writerFor(null))
        val dir = Files.createTempDirectory("api-pair-legacy").toFile()
        ApiPairStore.androidSdk = 23
        try {
            val file = ApiPairStore.file(java.io.File(dir, "tdlib"))
            val record = ApiPairRecord(wanted = ApiPair.of(42, hash), bound = ApiPair.of(42, hash))
            assertTrue(ApiPairStore.write(file, record))
            assertEquals(record, ApiPairStore.read(file))
            assertEquals(listOf(file.name), dir.list()!!.toList())
            if ("posix" in java.nio.file.FileSystems.getDefault().supportedFileAttributeViews()) {
                assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
            }
        } finally {
            ApiPairStore.androidSdk = null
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
            // A copy a killed process left beside the named profile's file goes with it.
            val leftover = java.io.File(ApiPairStore.file(named.databaseDir).path + ".tmp").apply { writeText(hash) }
            AccountDirs.wipe(named)
            assertFalse(ApiPairStore.file(named.databaseDir).exists())
            assertFalse(leftover.exists())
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
                assertEquals(Credentials(43, other), ApiPairStore.pick(builtIn, ApiPairStore.read(file)!!, databaseOnDisk = false).credentials)
                // Back to the built in one, asked for while signed in: nothing of the old pair is left after the sign out.
                ApiPairStore.write(file, ApiPairRecord(wanted = null, bound = pair))
                ApiPairStore.afterSignOut(file)
                assertFalse(database, file.exists())
                assertEquals(builtIn, ApiPairStore.pick(builtIn, ApiPairStore.read(file)!!, databaseOnDisk = false).credentials)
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
