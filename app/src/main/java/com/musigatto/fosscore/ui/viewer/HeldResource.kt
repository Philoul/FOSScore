package com.musigatto.fosscore.ui.viewer

/**
 * Something heavy opened the first time a reading needs it ([get]) and closed when the last
 * reading holding it ends ([hold]): the OCR's language data stays in memory only while a PDF is read.
 */
internal class HeldResource<T : AutoCloseable>(private val open: () -> T?) {
    private var value: T? = null
    private var holders = 0

    /** Runs [block] holding the resource: closed after it unless another reading still holds it. */
    inline fun <R> hold(block: () -> R): R {
        enter()
        try {
            return block()
        } finally {
            leave()
        }
    }

    @PublishedApi
    @Synchronized
    internal fun enter() {
        holders++
    }

    @PublishedApi
    @Synchronized
    internal fun leave() {
        holders--
        if (holders <= 0) {
            holders = 0
            value?.close()
            value = null
        }
    }

    /** The resource, opened if it is not (null when it cannot be); to be called while held. */
    @Synchronized
    fun get(): T? = value ?: open()?.also { value = it }
}
