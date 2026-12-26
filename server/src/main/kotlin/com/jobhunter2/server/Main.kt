package com.jobhunter2.server

import com.jobhunter2.extraction.ClaudeClient
import com.jobhunter2.extraction.ClaudeModel
import com.jobhunter2.extraction.CvMatcher
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.pages.PageLoader
import com.jobhunter2.server.db.ApplicationStore
import com.jobhunter2.server.db.Database
import com.jobhunter2.server.db.MatchStore
import com.jobhunter2.server.db.ProfileStore
import com.jobhunter2.server.db.VacancyStore
import com.zaxxer.hikari.pool.HikariPool.PoolInitializationException
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import kotlin.system.exitProcess

private val log = LoggerFactory.getLogger("com.jobhunter2.server.Main")

fun main() {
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

    val store = VacancyStore(database, config.dailyLimitUsd)
    val applications = ApplicationStore(database)
    val profiles = ProfileStore(database)
    val claude = ClaudeClient.fromEnv(ClaudeModel.SONNET)
    val pages = PageLoader()
    val matchStore = MatchStore(database, config.dailyLimitUsd)
    val matchRunner = MatchRunner(matchStore, CvMatcher(claude)::match)
    val runner = AnalysisRunner(store, pages::load, FactExtractor(claude)::extract, matchRunner::start)

    runBlocking {
        // Before the first request: nobody should see a verdict of old rules.
        log.info("Verdicts computed again, {} were out of date", store.recalculate())
        runner.resume()
        matchRunner.resume()
    }
    embeddedServer(Netty, port = config.port, host = config.host) {
        api(config.accessToken, isReady = database::isReady)
        routing {
            vacancies(store, runner)
            matches(matchStore, matchRunner)
            applications(applications)
            profile(profiles)
        }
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

private fun stop(reason: String): Nothing {
    System.err.println(reason)
    exitProcess(1)
}
