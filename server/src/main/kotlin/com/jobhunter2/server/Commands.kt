package com.jobhunter2.server

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import com.jobhunter2.server.db.AccountStore
import com.jobhunter2.server.db.MetricsStore
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

private const val USAGE =
    """Commands:
  session [ACCOUNT]   print a session for one hour, for requests by hand. ACCOUNT is needed when there are several
  close-sessions      close the sessions of all people. They sign in again, their data stay
  metrics             print the numbers for the report, see deploy/metrics.sh"""

/**
 * What only the owner can do, in the terminal of the server and never through the internet (spec 005, FR-12 and FR-13).
 * Returns an error, or null.
 */
internal suspend fun runCommand(
    arguments: List<String>,
    accounts: AccountStore,
    metrics: MetricsStore,
    print: (String) -> Unit,
): String? {
    when (arguments.first()) {
        "session" if arguments.size <= 2 -> return openSession(arguments.getOrNull(1), accounts, print)
        "close-sessions" if arguments.size == 1 -> print("Closed sessions: ${accounts.closeAllSessions()}")
        "metrics" if arguments.size == 1 -> print(Json.encodeToString(metrics.count()))
        else -> return USAGE
    }
    return null
}

private suspend fun openSession(wanted: String?, accounts: AccountStore, print: (String) -> Unit): String? {
    val known = accounts.all()
    val account =
        when {
            wanted != null -> known.find { it.id.toString() == wanted }?.id
            known.isEmpty() -> accounts.createWithoutPerson()
            else -> known.singleOrNull()?.id
        }
    val session = account?.let { accounts.openForAnHour(it) }
    if (session == null) {
        return known.joinToString("\n", prefix = "Name one of the accounts:\n") { "  ${it.id}, since ${it.createdAt}" }
    }
    print(session.key.value)
    return null
}

/** The output of a command goes to other commands, so nothing else is there. */
internal fun onlyWarnings() {
    (LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger).level = Level.WARN
}
