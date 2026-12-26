package tmpm1

import com.tmplayer.data.MediaName
import com.tmplayer.data.MediaText
import java.io.File
import kotlin.test.Test

class TmpM1CorpusTest {
    private fun un(s: String) = s.replace(Regex("""\\(.)""")) { when (it.groupValues[1]) { "n" -> "\n"; "t" -> "\t"; else -> it.groupValues[1] } }

    @Test
    fun dump() {
        val dir = "/tmp/tmp.Mzqw8E84EM"
        val rows = File(dir, "corpus.tsv").readLines().map { l -> val c = l.split('\t'); un(c[0]) to un(c.getOrElse(1) { "" }).ifEmpty { null } }
        fun run() = rows.map { (n, c) -> val full = MediaText.archiveName(n, c); full to MediaName.parse(full, c, maxYear = 2027) }
        var best = Long.MAX_VALUE
        repeat(8) { val t = System.nanoTime(); run(); best = minOf(best, System.nanoTime() - t) }
        File(dir, "out.tsv").writeText(run().joinToString("\n") { (f, p) ->
            listOf(f, p.title, p.year, p.season, p.episode, p.part, p.extra, p.lastEpisode, p.airDate, p.altTitle).joinToString("\t") { v -> v?.toString()?.replace('\t', ' ')?.replace('\n', ' ') ?: "" }
        } + "\n")
        File(dir, "time.txt").writeText("ms=" + best / 1_000_000 + "\n")
    }
}
