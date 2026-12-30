package com.tmplayer.desktop.os

import com.sun.jna.Callback
import com.sun.jna.CallbackReference
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

/**
 * `NSWorkspaceWillSleepNotification` and the screen's lock notifications, through the Objective-C
 * runtime with JNA. Written against Apple's documentation and not run on a Mac.
 */
internal class MacSleepWatch(private val onEvent: (PowerEvent) -> Unit) : AutoCloseable {

    private val objc = NativeLibrary.getInstance("objc")
    private val send = objc.getFunction("objc_msgSend")
    private val system = NativeLibrary.getInstance("System")
    private val observers = mutableListOf<Pair<Pointer, Pointer>>()

    init {
        // Loaded for NSWorkspace; AWT has Foundation already.
        val _ = NativeLibrary.getInstance("/System/Library/Frameworks/AppKit.framework/AppKit")
        val workspace = msg(msg(cls("NSWorkspace"), "sharedWorkspace"), "notificationCenter")
        val distributed = msg(cls("NSDistributedNotificationCenter"), "defaultCenter")
        for ((name, event) in NAMES) {
            observe(if (name.startsWith("com.apple.")) distributed else workspace, name, event)
        }
    }

    private fun observe(center: Pointer, name: String, event: PowerEvent) {
        val invoke = object : Block {
            override fun invoke(block: Pointer?, notification: Pointer?) {
                val _ = runCatching { onEvent(event) }
            }
        }
        val block = globalBlock(invoke)
        kept += invoke
        val text = msg(cls("NSString"), "stringWithUTF8String:", name)
        val observer = msg(center, "addObserverForName:object:queue:usingBlock:", text, Pointer.NULL, Pointer.NULL, block)
        observers += center to observer
    }

    override fun close() {
        observers.forEach { (center, observer) -> val _ = runCatching { msg(center, "removeObserver:", observer) } }
        observers.clear()
    }

    /** `void (^)(NSNotification *)` as a global block, kept for the life of the process. */
    private fun globalBlock(invoke: Block): Memory {
        val descriptor = Memory(16).apply {
            setLong(0, 0L)
            setLong(8, BLOCK_SIZE)
        }
        val literal = Memory(BLOCK_SIZE)
        literal.setPointer(0, system.getGlobalVariableAddress("_NSConcreteGlobalBlock"))
        literal.setInt(8, BLOCK_IS_GLOBAL)
        literal.setInt(12, 0)
        literal.setPointer(16, CallbackReference.getFunctionPointer(invoke))
        literal.setPointer(24, descriptor)
        kept += descriptor
        kept += literal
        return literal
    }

    private fun cls(name: String): Pointer = objc.getFunction("objc_getClass")
        .invokePointer(arrayOf<Any?>(name)) ?: error("no class $name")

    private fun msg(receiver: Pointer, selector: String, vararg args: Any?): Pointer {
        val sel = objc.getFunction("sel_registerName").invokePointer(arrayOf<Any?>(selector))
        return send.invokePointer(arrayOf<Any?>(receiver, sel, *args)) ?: Pointer.NULL
    }

    private interface Block : Callback {
        fun invoke(block: Pointer?, notification: Pointer?)
    }

    companion object {
        private const val BLOCK_IS_GLOBAL = 1 shl 28
        private const val BLOCK_SIZE = 32L

        /** A block still on its way when an observer is removed must find its memory. */
        private val kept = java.util.Collections.synchronizedList(mutableListOf<Any>())

        /** The notifications and what each says; the `com.apple.` ones are posted to every process. */
        val NAMES = mapOf(
            "NSWorkspaceWillSleepNotification" to PowerEvent.Sleep,
            "NSWorkspaceDidWakeNotification" to PowerEvent.Wake,
            "com.apple.screenIsLocked" to PowerEvent.Lock,
            "com.apple.screenIsUnlocked" to PowerEvent.Unlock,
        )
    }
}
