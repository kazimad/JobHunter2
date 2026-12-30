package com.jobhunter2.app

import android.app.Application
import androidx.work.Configuration
import com.jobhunter2.app.data.crashes.reportCrashes
import com.jobhunter2.app.di.AndroidGraph
import dev.zacsweers.metro.createGraphFactory

/** The system makes it first, so [graph] with all objects lives here. */
class JobHunterApp :
    Application(),
    Configuration.Provider {
    val graph by lazy { createGraphFactory<AndroidGraph.Factory>().create(this) }
    override val workManagerConfiguration get() = Configuration.Builder().setWorkerFactory(graph.workers).build()

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(graph.shownActivity)
        reportCrashes(this)
    }
}
