package com.tmplayer.data

import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AlternativeVideo
import dev.g000sha256.tdl.dto.Document
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.Video
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.io.File
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicLong
import java.util.function.BiFunction
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn

/**
 * A signed in TDLib answering from two maps, put where [Td] keeps its client, for the code that
 * asks the live client about files and messages.
 *
 * [files] is what each file id names in this run; [messages] what each message holds now. Both may
 * be changed mid test. `TdlClient` is an abstract class of a thousand methods, so the subclass is
 * generated: every method comes to [answer].
 */
class FakeTelegram {

    /** A file of [size] bytes, [path] the part of it on disk (null: nothing fetched). */
    class Held(val size: Long, val path: File?)

    val files = mutableMapOf<Int, Held>()

    /** Message id to the file id and size of the video in it. A message not here is not answered. */
    val messages = mutableMapOf<Long, Pair<Int, Long>>()

    /** Message id to Telegram's copies of its video (file id to size, 0 unsized). */
    val copies = mutableMapOf<Long, List<Pair<Int, Long>>>()

    /** Messages deleted on Telegram: answered, unlike one that is merely not in [messages]. */
    val gone = mutableSetOf<Long>()

    /** The file ids TDLib was told to delete; the bytes under each go with it. */
    val deleted = mutableListOf<Int>()

    /** Every call by name, and the byte each `downloadFile` asked to begin at. */
    val calls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
    val fetchedFrom: MutableList<Long> = java.util.Collections.synchronizedList(mutableListOf())

    /** `downloadFile` answers: the whole file is written here, under its id. Null: it is refused. */
    var arrivesIn: File? = null

    private fun fetched(id: Int): Any {
        val folder = arrivesIn ?: return failure(404, "Not Found")
        val size = files[id]?.size ?: return failure(404, "Not Found")
        files[id] = Held(size, folder.resolve("fetched$id").apply { writeBytes(ByteArray(size.toInt())) })
        return file(id)
    }

    /** How long a message takes to answer; [onAsk] runs at each question, [mostAsked] is how many were out at once. */
    /** The chats `getChat` was asked about; none is answered. */
    val chatsAsked = mutableListOf<Long>()

    /** The client [install] put in. */
    lateinit var client: TdlClient
        private set

    var lag = 0L
    var onAsk: () -> Unit = {}
    var mostAsked = 0
        private set
    private var asked = 0

    private fun late(continuation: Continuation<Any?>, args: Array<Any?>): Any? {
        val wait: suspend () -> Any? = {
            synchronized(this) { mostAsked = maxOf(mostAsked, ++asked) }
            try {
                delay(lag)
                message(args[0] as Long, args[1] as Long)
            } finally {
                synchronized(this) { asked-- }
            }
        }
        return wait.startCoroutineUninterceptedOrReturn(continuation)
    }

    @Suppress("UNCHECKED_CAST")
    private fun never(method: String, args: Array<Any?>): Any? {
        calls += method
        val wait: suspend () -> Any? = { awaitCancellation() }
        return wait.startCoroutineUninterceptedOrReturn(args.last() as Continuation<Any?>)
    }

    fun whole(id: Int, file: File) {
        files[id] = Held(file.length(), file)
    }

    fun install() {
        client = generate()
        val generation = (field("generation").get(Td) as AtomicLong).get()
        val session = TdSession::class.java.constructors.first { it.parameterCount == 3 }
            .newInstance(client, generation.also(FileIdScope::started), Accounts.stamp)
        field("current").set(Td, client)
        flow("_session").value = session
        flow("_auth").value = AuthState.Ready
        flow("_connected").value = true
    }

    fun uninstall() {
        field("current").set(Td, null)
        flow("_session").value = null
        flow("_auth").value = AuthState.Connecting
        flow("_connected").value = false
    }

    /** A new client in place of the one there: a new generation, so file ids are numbered afresh. */
    fun renew() {
        val _ = (field("generation").get(Td) as AtomicLong).incrementAndGet()
        install()
    }

    private fun field(name: String) = Td::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun flow(name: String) = field(name).get(Td) as MutableStateFlow<Any?>

    /** Answers a call by its name and arguments before anything below does: the TDLib object it gives, or null to leave it to the maps. */
    var answering: ((method: String, args: Array<Any?>) -> Any?)? = null

    /** Refuses a call with the code and words it gives, or null to leave it to the rest. */
    var refusing: ((method: String, args: Array<Any?>) -> Pair<Int, String>?)? = null

    /** Calls by name that are never answered. */
    var silent = emptySet<String>()

    private fun answer(method: String, args: Array<Any?>): Any? =
        if (method in silent) never(method, args) else refusing?.invoke(method, args)?.let { (code, words) -> calls += method; failure(code, words) } ?:
        answering?.invoke(method, args)?.let { calls += method; success(it) } ?: fromMaps(method, args)

    private fun fromMaps(method: String, args: Array<Any?>): Any? = when (method.also(calls::add)) {
        "downloadFile" -> {
            fetchedFrom += args[2] as Long
            fetched(args[0] as Int)
        }
        "getFile" -> file(args[0] as Int)
        "getMessage" -> {
            onAsk()
            @Suppress("UNCHECKED_CAST")
            if (lag > 0) late(args.last() as Continuation<Any?>, args) else message(args[0] as Long, args[1] as Long)
        }
        "getChat" -> {
            chatsAsked += args[0] as Long
            failure(404, "Not Found")
        }
        "deleteFile" -> {
            val id = args[0] as Int
            deleted += id
            val _ = files[id]?.path?.delete()
            failure(404, "Not Found")
        }
        else -> failure(404, "Not Found")
    }

    // TdlResult's constructors are internal to the TDLib binding.
    private fun success(result: Any): Any =
        TdlResult.Success::class.java.constructors.first { it.parameterCount == 1 }.newInstance(result)

    private fun failure(code: Int, message: String): Any =
        TdlResult.Failure::class.java.constructors.first { it.parameterCount == 2 }.newInstance(code, message)

    private fun tdFile(id: Int, size: Long, path: File?): TdFile {
        val landed = path?.takeIf { it.isFile }?.length() ?: 0L
        val local = LocalFile(path?.takeIf { it.isFile }?.absolutePath.orEmpty(), true, true, false, landed == size && size > 0, 0, landed, landed)
        return TdFile(id, size, size, local, RemoteFile("", "", false, true, size))
    }

    private fun file(id: Int): Any =
        files[id]?.let { success(tdFile(id, it.size, it.path)) } ?: failure(404, "Not Found")

    private fun message(chatId: Long, messageId: Long): Any {
        if (messageId in gone) return failure(404, "Not Found")
        val (id, size) = messages[messageId] ?: return failure(500, "no answer")
        val video = tdFile(id, size, files[id]?.path)
        return success(
            Message(
                id = messageId, senderId = MessageSenderUser(1), receiverId = null, chatId = chatId, sendingState = null,
                schedulingState = null, isOutgoing = false, isPinned = false, isFromOffline = false, canBeSaved = true,
                hasTimestampedMedia = false, isChannelPost = true, isPaidStarSuggestedPost = false,
                isPaidGramSuggestedPost = false, containsUnreadMention = false, containsUnreadPollVotes = false,
                date = 1_700_000_000, editDate = 0, forwardInfo = null, importInfo = null, interactionInfo = null,
                unreadReactions = emptyArray(), factCheck = null, suggestedPostInfo = null, replyTo = null,
                topicId = null, selfDestructType = null, selfDestructIn = 0.0, autoDeleteIn = 0.0, viaBotUserId = 0,
                guestBotCallerId = null, senderBusinessBotUserId = 0, senderBoostCount = 0, senderTag = "",
                paidMessageStarCount = 0, authorSignature = "", mediaAlbumId = 0, effectId = 0, restrictionInfo = null,
                summaryLanguageCode = "",
                content = copies[messageId]?.let { withCopies(video, it) }
                    ?: MessageDocument(Document("Clip.mkv", "video/x-matroska", null, null, video), FormattedText("", emptyArray())),
                ephemeralContent = null, replyMarkup = null, ephemeralMessageId = 0, chatInstance = 0,
            ),
        )
    }

    private fun withCopies(upload: TdFile, held: List<Pair<Int, Long>>) = MessageVideo(
        Video(60, 1920, 1080, "Clip.mkv", "video/x-matroska", false, true, null, null, upload),
        held.mapIndexed { index, (id, size) ->
            val height = 720 - 240 * index
            AlternativeVideo(index + 1L, height * 16 / 9, height, "h264", tdFile(0, 0, null), tdFile(id, size, null))
        }.toTypedArray(),
        emptyArray(), null, 0, FormattedText("", emptyArray()), false, false, false,
    )

    private fun generate(): TdlClient {
        val name = "com/tmplayer/data/GeneratedTdlClient"
        val parent = Type.getInternalName(TdlClient::class.java)
        val handler = Type.getDescriptor(BiFunction::class.java)
        val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, parent, null)
        writer.visitField(Opcodes.ACC_PRIVATE, "handler", handler, null, null).visitEnd()
        writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "($handler)V", null, null).run {
            visitCode()
            visitVarInsn(Opcodes.ALOAD, 0)
            visitMethodInsn(Opcodes.INVOKESPECIAL, parent, "<init>", "()V", false)
            visitVarInsn(Opcodes.ALOAD, 0)
            visitVarInsn(Opcodes.ALOAD, 1)
            visitFieldInsn(Opcodes.PUTFIELD, name, "handler", handler)
            visitInsn(Opcodes.RETURN)
            visitMaxs(0, 0)
            visitEnd()
        }
        for (method in TdlClient::class.java.declaredMethods.filter { Modifier.isAbstract(it.modifiers) }) {
            val arguments = Type.getArgumentTypes(method)
            writer.visitMethod(Opcodes.ACC_PUBLIC, method.name, Type.getMethodDescriptor(method), null, null).run {
                visitCode()
                visitVarInsn(Opcodes.ALOAD, 0)
                visitFieldInsn(Opcodes.GETFIELD, name, "handler", handler)
                visitLdcInsn(method.name)
                visitLdcInsn(arguments.size)
                visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object")
                var slot = 1
                arguments.forEachIndexed { index, type ->
                    visitInsn(Opcodes.DUP)
                    visitLdcInsn(index)
                    visitVarInsn(type.getOpcode(Opcodes.ILOAD), slot)
                    boxOf(type)?.let { visitMethodInsn(Opcodes.INVOKESTATIC, it, "valueOf", "(${type.descriptor})L$it;", false) }
                    visitInsn(Opcodes.AASTORE)
                    slot += type.size
                }
                visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/BiFunction", "apply", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", true)
                visitTypeInsn(Opcodes.CHECKCAST, Type.getReturnType(method).internalName)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(0, 0)
                visitEnd()
            }
        }
        writer.visitEnd()
        val bytes = writer.toByteArray()
        val loader = object : ClassLoader(FakeTelegram::class.java.classLoader) {
            fun define(): Class<*> = defineClass(name.replace('/', '.'), bytes, 0, bytes.size)
        }
        val answering = BiFunction<String, Array<Any?>, Any?> { method, args -> answer(method, args) }
        return loader.define().getConstructor(BiFunction::class.java).newInstance(answering) as TdlClient
    }

    private fun boxOf(type: Type): String? = when (type.sort) {
        Type.BOOLEAN -> "java/lang/Boolean"
        Type.INT -> "java/lang/Integer"
        Type.LONG -> "java/lang/Long"
        Type.DOUBLE -> "java/lang/Double"
        else -> null
    }
}
