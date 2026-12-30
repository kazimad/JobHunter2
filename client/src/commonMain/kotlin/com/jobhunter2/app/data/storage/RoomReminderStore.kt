package com.jobhunter2.app.data.storage

import com.jobhunter2.app.domain.applications.SavedApplication
import com.jobhunter2.app.domain.reminders.ReminderStore
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Inject
class RoomReminderStore(
    private val dao: ApplicationDao,
) : ReminderStore {
    override fun watchAll(): Flow<List<SavedApplication>> =
        dao.watchAll().map { rows ->
            rows.map { it.toApplication() }
        }

    override suspend fun all(): List<SavedApplication> = dao.all().map { it.toApplication() }

    override suspend fun reminded(steps: List<SavedApplication>) = dao.reminded(steps.map { it.summary })
}
