package com.jobhunter2.server

import com.jobhunter2.extraction.ClaudeClient
import com.jobhunter2.extraction.ClaudeModel
import com.jobhunter2.extraction.FactExtractor
import com.jobhunter2.pages.PageLoader
import com.jobhunter2.server.db.Database
import com.jobhunter2.server.db.VacancyStore
import com.zaxxer.hikari.pool.HikariPool.PoolInitializationException
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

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
    val claude = ClaudeClient.fromEnv(ClaudeModel.SONNET)
    val pages = PageLoader()
    val runner = AnalysisRunner(store, config.criteria, pages::load, FactExtractor(claude)::extract)

    runBlocking {
        // Before the first request: nobody should see a verdict for old criteria.
        runner.recalculate()
        runner.resume()
    }
    embeddedServer(Netty, port = config.port, host = config.host) {
        api(config.accessToken, isReady = database::isReady)
        routing { vacancies(store, runner) }
        monitor.subscribe(ApplicationStopped) {
            runner.close()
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
