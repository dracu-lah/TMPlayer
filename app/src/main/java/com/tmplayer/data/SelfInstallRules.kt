package com.tmplayer.data

import android.content.pm.PackageInstaller
import android.content.pm.PackageManager

/**
 * Pure eligibility rules for Android's silent self-update path
 * (`PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED`).
 */
object SilentUpdateRule {
    const val ANDROID_12: Int = 31
    private const val ANDROID_14: Int = 34

    private const val ANDROID_9: Int = 28

    /**
     * Whether an update goes through a `PackageInstaller` session rather than the system's
     * installer screen: on Android 12 and later always; on Android 9 when the APK carries a
     * profile for it ([hasProfile]), which only a session can pass on. Android 6 to 8 have no
     * use for one; 10 and 11 are not tried yet, and do not let the app come back by itself.
     */
    fun usesSession(sdk: Int, hasProfile: Boolean): Boolean =
        sdk >= ANDROID_12 || (sdk == ANDROID_9 && hasProfile)

    /**
     * Minimum `targetSdkVersion` required by Android for silent updates on [sdk],
     * or `null` on Android releases that do not support silent updates (below API 31).
     */
    fun minTargetSdk(sdk: Int): Int? = when {
        sdk < ANDROID_12 -> null
        sdk == 31 || sdk == 32 -> 29
        sdk == 33 -> 30
        sdk == 34 -> 31
        else -> sdk - 2
    }

    /**
     * Whether Android allows installing [apkPackage] silently on a device running [sdk].
     */
    fun allows(
        sdk: Int,
        selfPackage: String,
        apkPackage: String?,
        targetSdk: Int?,
        updateOwner: String?,
        mayInstall: Boolean,
        refusedOn: Long,
    ): Boolean {
        val minTarget = minTargetSdk(sdk) ?: return false
        if (!mayInstall) return false
        if (apkPackage == null || apkPackage != selfPackage) return false
        if (targetSdk == null || targetSdk < minTarget) return false
        if (sdk >= ANDROID_14 && !updateOwner.isNullOrEmpty() && updateOwner != selfPackage) {
            return false
        }
        if (refusedOn > 0L && sdk.toLong() <= refusedOn) return false
        return true
    }
}

/**
 * Package identity, version, and signing certificate digests for an installed or downloaded APK.
 */
data class ApkFacts(
    val packageName: String,
    val versionCode: Long,
    val signers: Set<String>,
    val pastSigners: Set<String> = emptySet(),
    val targetSdk: Int? = null,
)

/**
 * Verifies a downloaded APK's metadata against the currently installed app before installation.
 */
object ApkCheck {
    enum class Verdict {
        Ok,
        Unreadable,
        WrongPackage,
        WrongSigner,
        NotNewer,
    }

    fun verify(candidate: ApkFacts?, installed: ApkFacts): Verdict {
        if (candidate == null) return Verdict.Unreadable
        if (candidate.packageName != installed.packageName) return Verdict.WrongPackage
        if (candidate.signers.isEmpty()) return Verdict.Unreadable
        if (installed.signers.isEmpty()) return Verdict.WrongSigner
        val sameSigner = candidate.signers == installed.signers ||
            (candidate.pastSigners.isNotEmpty() && installed.signers.all { it in candidate.pastSigners })
        if (!sameSigner) return Verdict.WrongSigner
        if (candidate.versionCode <= installed.versionCode) return Verdict.NotNewer
        return Verdict.Ok
    }
}

/**
 * Translates `PackageInstaller` status broadcasts into structured steps, retry/fallback choices,
 * and terminal outcomes.
 */
object SessionSteps {
    enum class Step {
        Installed,
        Confirm,
        Cancelled,
        Blocked,
        SilentRefused,
        Conflict,
        Storage,
        Incompatible,
        Dead,
        Failed,
    }

    enum class Next {
        AskInstead,
        SystemInstaller,
        Finish,
    }

    enum class Ending {
        Installed,
        Cancelled,
        Blocked,
        NeedsViewer,
        Conflict,
        Storage,
        Incompatible,
        Failed,
    }

    fun step(
        status: Int,
        silent: Boolean,
        shown: Boolean,
        message: String? = null,
    ): Step = when (status) {
        PackageInstaller.STATUS_SUCCESS -> Step.Installed
        PackageInstaller.STATUS_PENDING_USER_ACTION -> Step.Confirm
        PackageInstaller.STATUS_FAILURE_BLOCKED -> Step.Blocked
        PackageInstaller.STATUS_FAILURE_ABORTED ->
            // Android reports its verifier's refusal as ABORTED too: only the message tells it from a "no".
            if (isDeviceBlockMessage(message)) Step.Blocked
            else if (silent && !shown) Step.SilentRefused else Step.Cancelled
        PackageInstaller.STATUS_FAILURE_CONFLICT -> Step.Conflict
        PackageInstaller.STATUS_FAILURE_STORAGE -> Step.Storage
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
            // A device policy that forbids installs arrives as INCOMPATIBLE.
            if (isDeviceBlockMessage(message)) Step.Blocked else Step.Incompatible
        else -> when {
            isDeviceBlockMessage(message) -> Step.Blocked
            isDeadSessionMessage(message) -> Step.Dead
            else -> Step.Failed
        }
    }

    private fun isDeviceBlockMessage(message: String?): Boolean {
        val text = message?.uppercase() ?: return false
        return "INSTALL_FAILED_VERIFICATION_FAILURE" in text || "INSTALL_FAILED_USER_RESTRICTED" in text
    }

    private fun isDeadSessionMessage(message: String?): Boolean {
        val text = message?.lowercase() ?: return false
        return "session dead" in text || "abandoned" in text
    }

    /**
     * What follows [step] on a device running [sdk]. Below Android 12 the system's installer
     * screen installed updates before the session did, so any failure of the session's own goes
     * there, once. Not a "no" from the viewer, and not a conflict, which that screen hits too.
     */
    fun next(step: Step, foreground: Boolean, sdk: Int): Next = when (step) {
        Step.SilentRefused -> if (foreground) Next.AskInstead else Next.Finish
        Step.Dead -> if (foreground) Next.SystemInstaller else Next.Finish
        Step.Failed, Step.Blocked, Step.Storage, Step.Incompatible ->
            if (sdk < SilentUpdateRule.ANDROID_12 && foreground) Next.SystemInstaller else Next.Finish
        else -> Next.Finish
    }

    fun remembersRefusal(step: Step): Boolean = step == Step.SilentRefused

    fun result(step: Step): Ending = when (step) {
        Step.Installed -> Ending.Installed
        Step.Cancelled -> Ending.Cancelled
        Step.Blocked -> Ending.Blocked
        Step.SilentRefused, Step.Confirm -> Ending.NeedsViewer
        Step.Conflict -> Ending.Conflict
        Step.Storage -> Ending.Storage
        Step.Incompatible -> Ending.Incompatible
        Step.Dead, Step.Failed -> Ending.Failed
    }
}

/**
 * Flags for `getPackageArchiveInfo` so the APK's signers come back. API 28 and 29 fill signers
 * only when GET_SIGNATURES is set, so both flags are passed from API 28 up.
 */
@Suppress("DEPRECATION")
fun archiveSigningFlags(sdk: Int): Int =
    if (sdk >= 28) {
        PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
    } else {
        PackageManager.GET_SIGNATURES
    }
