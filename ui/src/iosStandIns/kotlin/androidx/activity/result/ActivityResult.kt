package androidx.activity.result

abstract class ActivityResultLauncher<I> {
    abstract fun launch(input: I)
    fun launch(input: I, options: Any?) = launch(input)
    abstract fun unregister()
}

class ActivityResult(val resultCode: Int, val data: android.content.Intent?)

/** A store's consent screen (Google Play's in-app update flow), which iOS has none of: never made, only named. */
class IntentSenderRequest

/** What a photo picker is asked for: the kind of media it may offer. */
class PickVisualMediaRequest(val mediaType: androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.VisualMediaType)

/** What an activity result is handed to, androidx's. */
fun interface ActivityResultCallback<O> {
    fun onActivityResult(result: O)
}
