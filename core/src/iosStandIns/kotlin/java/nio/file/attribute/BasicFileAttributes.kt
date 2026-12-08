package java.nio.file.attribute

/** What a path says about itself, java.nio's: the kind and the size. */
interface BasicFileAttributes {
    val isDirectory: Boolean
    val isRegularFile: Boolean
    fun size(): Long
}
