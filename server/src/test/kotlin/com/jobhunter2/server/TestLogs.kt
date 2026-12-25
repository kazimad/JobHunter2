package com.jobhunter2.server

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.ConsoleAppender
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory

/** The logs exactly as the server prints them, `logback.xml` included. */
internal fun logsOf(action: () -> Unit): String {
    val root = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
    val encoder = (root.getAppender("STDOUT") as ConsoleAppender<ILoggingEvent>).encoder
    val events = ListAppender<ILoggingEvent>().apply { start() }
    root.addAppender(events)
    try {
        action()
    } finally {
        root.detachAppender(events)
    }
    return events.list.joinToString("") { encoder.encode(it).decodeToString() }
}
