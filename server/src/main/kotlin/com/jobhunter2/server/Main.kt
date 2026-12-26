package com.jobhunter2.server

import com.jobhunter2.extraction.ClaudeClient
import com.jobhunter2.extraction.CvMatcher
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.extraction.SERVER_MODEL
import com.jobhunter2.pages.PageLoader
import com.jobhunter2.server.db.AccountStore
import com.jobhunter2.server.db.ApplicationStore
import com.jobhunter2.server.db.Database
import com.jobhunter2.server.db.MatchStore
import com.jobhunter2.server.db.MetricsStore
import com.jobhunter2.server.db.ProfileStore
import com.jobhunter2.server.db.VacancyStore
import com.zaxxer.hikari.pool.HikariPool.PoolInitializationException
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import java.sql.SQLException
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.hours

private val log = LoggerFactory.getLogger("com.jobhunter2.server.Main")

/** Without [arguments] it is the server. With them it is a command for its owner, see [runCommand]. */
fun main(arguments: Array<String>) {
    if (arguments.isNotEmpty()) onlyWarnings()
    val config =
        try {
            ServerConfig.from(System.getenv())
        } catch (e: ConfigException) {
            stop(e.message.orEmpty())
        }
    val database =
        try {
            Database(config.database)
        } catch (_: PoolInitializationException) {
            stop(
                "Cannot connect to the database. Is it running? Are DATABASE_URL, DATABASE_USER and DATABASE_PASSWORD right?",
            )
        }
    database.migrate()
    val accounts = AccountStore(database)
    if (arguments.isEmpty()) return serve(config, database, accounts)

    val error =
        database.use {
            runBlocking {
                runCommand(
                    arguments.toList(),
                    accounts,
                    MetricsStore(database),
                    ::println,
                )
            }
        }
    if (error != null) stop(error)
}

private fun serve(config: ServerConfig, database: Database, accounts: AccountStore) {
    val claude = ClaudeClient.fromEnv(SERVER_MODEL)
    val pages = PageLoader()
    val matches = MatchStore(database, config.limits)
    val matchRunner = MatchRunner(matches, CvMatcher(claude)::match)
    val vacancies = VacancyStore(database, config.limits)
    val runner = AnalysisRunner(vacancies, pages::load, FactExtractor(claude)::extract, matchRunner::start)
    val services =
        Services(
            SignIn(GoogleTokens(config.googleClientId), config.invited, accounts),
            accounts,
            vacancies,
            runner,
            matches,
            matchRunner,
            ApplicationStore(database),
            ProfileStore(database),
        )

    runBlocking {
        // Before the first request: nobody should see a verdict of old rules.
        log.info("Verdicts computed again, {} were out of date", vacancies.recalculate())
        runner.resume()
        matchRunner.resume()
    }
    embeddedServer(Netty, port = config.port, host = config.host) {
        jobHunter(services, isReady = database::isReady)
        launch { deleteEndedSessions(accounts) }
        monitor.subscribe(ApplicationStopped) {
            // This one starts the others, so it stops first.
            runner.close()
            matchRunner.close()
            pages.close()
            claude.close()
            database.close()
        }
    }.start(wait = true)
}

private suspend fun deleteEndedSessions(accounts: AccountStore) {
    while (true) {
        try {
            accounts.deleteEndedSessions()
        } catch (e: SQLException) {
            log.warn("Ended sessions are not deleted: {}", e.javaClass.simpleName)
        }
        delay(1.hours)
    }
}

private fun stop(reason: String): Nothing {
    System.err.println(reason)
    exitProcess(1)
}
