package com.jobhunter2.ios.data

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.timeIntervalSinceNow

/**
 * A file that is there while this phone deletes everything. The other process sees it, and sends and saves nothing (spec 004, AC-52).
 * It gets old by itself: iOS can stop the app in the middle.
 */
@OptIn(ExperimentalForeignApi::class)
internal class DeletionMark(
    private val path: String,
) {
    private val files = NSFileManager.defaultManager
    private var isOwn = false

    val isOfAnother: Boolean
        get() {
            if (isOwn) return false
            val time = files.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate ?: return false
            return -time.timeIntervalSinceNow < OLD_SECONDS
        }

    suspend fun <T> around(block: suspend () -> T): T {
        isOwn = true
        files.createFileAtPath(path, null, null)
        try {
            return block()
        } finally {
            files.removeItemAtPath(path, null)
            isOwn = false
        }
    }

    private companion object {
        /** Longer than a request to the server can take. */
        const val OLD_SECONDS = 60
    }
}
