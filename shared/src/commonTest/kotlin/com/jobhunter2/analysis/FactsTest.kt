package com.jobhunter2.analysis

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class FactsTest {
    @Test
    fun labelFromTheFormIsReadAsFacts() {
        val json = """
            {"work_mode": {"value": "remote", "quote": "fully remote"}, "contract": {"value": ["b2b"], "quote": "B2B contract"},
             "workload": {"value": "part_time", "quote": "20 h", "hours_min": 20, "hours_max": 20}}
        """
        val expected =
            Facts(
                workMode = ChoiceFact(WorkMode.REMOTE, "fully remote"),
                contract = ContractFact(setOf(ContractType.B2B), "B2B contract"),
                workload = WorkloadFact(Workload.PART_TIME, 20.0, 20.0, "20 h"),
            )
        assertEquals(expected, Json.decodeFromString<Facts>(json))
    }
}
