package com.jobhunter2.app

import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.setenv
import platform.posix.unsetenv

/** An app cannot change the zone of an iPhone, but the system reads this variable before its own setting. */
@OptIn(ExperimentalForeignApi::class)
actual fun setTimeZone(id: String?) {
    if (id == null) unsetenv("TZ") else setenv("TZ", id, 1)
}
