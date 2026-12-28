package com.tmplayer.data

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnrTraceTest {

    private val trace = """
        ----- pid 123 at 2026-12-28 04:40:44 -----
        Cmd line: com.tmplayer

        "Signal Catcher" daemon prio=10 tid=6 Runnable
          at com.other.Thread.run(Thread.java:1)

        "main" prio=5 tid=1 Blocked
          | group="main" sCount=1 ucsCount=0 flags=1 obj=0x72 self=0xb4
          | state=S schedTimes=( 1 2 3 ) utm=1 stm=2 core=0 HZ=100
          native: #00 pc 000000000009bc8c  /apex/com.android.runtime/lib64/bionic/libc.so (__epoll_pwait+8)
          at android.content.res.AssetManager.nativeOpenXmlAsset(Native method)
          at android.widget.ImageButton.<init>(ImageButton.java:91)
          - locked <0x0a1b2c3d> (a java.lang.Object)
          at a.b.c(SourceFile:12)
          - waiting to lock <0x0f00ba11> (a com.tmplayer.data.Store) held by thread 23
          at com.tmplayer.player.PlayerActivity.attachSurface${'$'}lambda(PlayerActivity.kt)

        "Secret chat name" prio=5 tid=23 Waiting
          at com.tmplayer.Never.shown(Never.kt:1)
    """.trimIndent()

    @Test
    fun `the main thread's frames and what it waits for, nothing else`() {
        assertEquals(
            listOf(
                "state: Blocked",
                "at android.content.res.AssetManager.nativeOpenXmlAsset(native)",
                "at android.widget.ImageButton.<init>(SourceFile:91)",
                "at a.b.c(SourceFile:12)",
                "- waiting to lock a com.tmplayer.data.Store",
                "at com.tmplayer.player.PlayerActivity.attachSurface${'$'}lambda(SourceFile)",
            ),
            AnrTrace.mainThread(trace),
        )
    }

    @Test
    fun `forty frames at most`() {
        val deep = "\"main\" prio=5 tid=1 Native\n" + (1..200).joinToString("\n") { "  at a.B.c$it(B.java:$it)" }
        val frames = AnrTrace.mainThread(deep).filter { it.startsWith("at ") }
        assertEquals(40, frames.size)
        assertEquals("at a.B.c1(SourceFile:1)", frames.first())
    }

    @Test
    fun `arguments, messages and names never pass`() {
        val dirty = """
            "main" prio=5 tid=1 My Holiday.mkv
              at a.B.c(My Holiday.mkv)
              at a.B.d(/storage/emulated/0/Movies/x.mkv:3)
              at a.B.e(B.java:4) holding "chat name"
              at chat name.B.f(B.java:4)
              - waiting on <0x1> (a "secret") held by "name"
              java.lang.IllegalStateException: My Holiday.mkv
              at ${"x".repeat(5000)}.y(B.java:1)
        """.trimIndent()
        assertEquals(listOf("at a.B.c(SourceFile)", "at a.B.d(SourceFile)"), AnrTrace.mainThread(dirty))
    }

    @Test
    fun `empty, binary, cut, huge and no main thread give nothing`() {
        val random = Random(2028)
        val inputs = listOf(
            "",
            "\"main\"",
            "\"main\" prio=5 tid=1 Native\n  at a.B",
            String(random.nextBytes(100_000), Charsets.ISO_8859_1),
            "x".repeat(10_000_000),
            "\"main\" ".repeat(1_000_000),
            "\"Signal Catcher\" prio=5\n  at a.B.c(B.java:1)\n",
            trace.substringBefore("\"main\""),
        )
        for (input in inputs) assertEquals(emptyList(), AnrTrace.mainThread(input), input.take(80))
        for (cut in trace.indices step 7) assertTrue(AnrTrace.mainThread(trace.take(cut)).size <= 6)
    }
}
