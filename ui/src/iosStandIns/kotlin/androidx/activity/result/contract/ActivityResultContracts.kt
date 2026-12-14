package androidx.activity.result.contract

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest

abstract class ActivityResultContract<I, O> {
    abstract fun createIntent(context: Context, input: I): Intent
    abstract fun parseResult(resultCode: Int, intent: Intent?): O
}

/** The contracts :app uses, each answering with its "nothing chosen" result on iOS. */
object ActivityResultContracts {
    class OpenDocumentTree : ActivityResultContract<Uri?, Uri?>() {
        override fun createIntent(context: Context, input: Uri?): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = null
    }

    open class OpenDocument : ActivityResultContract<Array<String>, Uri?>() {
        override fun createIntent(context: Context, input: Array<String>): Intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = null
    }

    open class CreateDocument(private val mimeType: String = "*/*") : ActivityResultContract<String, Uri?>() {
        override fun createIntent(context: Context, input: String): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = null
    }

    class GetContent : ActivityResultContract<String, Uri?>() {
        override fun createIntent(context: Context, input: String): Intent = Intent(Intent.ACTION_GET_CONTENT)
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = null
    }

    class StartActivityForResult : ActivityResultContract<Intent, ActivityResult>() {
        override fun createIntent(context: Context, input: Intent): Intent = input
        override fun parseResult(resultCode: Int, intent: Intent?): ActivityResult = ActivityResult(resultCode, intent)
    }

    /** Google Play's consent screen: there is no store flow on iOS, so it answers "cancelled" (0). */
    class StartIntentSenderForResult : ActivityResultContract<IntentSenderRequest, ActivityResult>() {
        override fun createIntent(context: Context, input: IntentSenderRequest): Intent = Intent()
        override fun parseResult(resultCode: Int, intent: Intent?): ActivityResult = ActivityResult(resultCode, intent)
    }

    /** The system's photo picker: its answer on iOS is "nothing chosen" until the app has a picker of its own. */
    class PickVisualMedia : ActivityResultContract<PickVisualMediaRequest, Uri?>() {
        sealed interface VisualMediaType
        object ImageOnly : VisualMediaType
        object ImageAndVideo : VisualMediaType
        object VideoOnly : VisualMediaType

        override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent = Intent()
        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = null
    }

    class GetMultipleContents : ActivityResultContract<String, List<Uri>>() {
        override fun createIntent(context: Context, input: String): Intent = Intent(Intent.ACTION_GET_CONTENT)
        override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> = emptyList()
    }

    class RequestPermission : ActivityResultContract<String, Boolean>() {
        override fun createIntent(context: Context, input: String): Intent = Intent()
        override fun parseResult(resultCode: Int, intent: Intent?): Boolean = true
    }

    class RequestMultiplePermissions : ActivityResultContract<Array<String>, Map<String, Boolean>>() {
        override fun createIntent(context: Context, input: Array<String>): Intent = Intent()
        override fun parseResult(resultCode: Int, intent: Intent?): Map<String, Boolean> = emptyMap()
    }
}
