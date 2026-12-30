package com.jobhunter2.app.storage

import com.jobhunter2.app.reminders.ReminderStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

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
