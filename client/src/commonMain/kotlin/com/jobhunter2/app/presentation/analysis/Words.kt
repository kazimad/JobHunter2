package com.jobhunter2.app.presentation.analysis

/** The words of the phone in the language of the app. Every system keeps them in its own way. */
interface Words {
    /** [arguments] take the places in the text, in the same order. */
    fun text(word: Word, vararg arguments: String): String

    /** At most two digits after the point, as people write numbers in this language. */
    fun number(value: Double): String
}

/** What [FactWords] can say. */
enum class Word {
    FIELD_WORK_MODE,
    FIELD_REGION,
    FIELD_CONTRACT,
    FIELD_POLISH,
    FIELD_ENGLISH,
    FIELD_WORKLOAD,
    FIELD_RATE,
    FIELD_EXCLUSIVITY,
    QUESTION_WORK_MODE,
    QUESTION_REGION,
    QUESTION_CONTRACT,
    QUESTION_POLISH,
    QUESTION_ENGLISH,
    QUESTION_WORKLOAD,
    QUESTION_RATE,
    QUESTION_EXCLUSIVITY,
    WORKLOAD_HOURS,
    RANGE,
    RANGE_TO,
    RANGE_FROM,
    CRITERIA_VALUE,
    CRITERIA_PARALLEL,
    FACT_NOT_STATED,
    RATE_STATED,
    CURRENCY_OTHER,
    WORK_MODE_REMOTE,
    WORK_MODE_REMOTE_WITH_VISITS,
    WORK_MODE_HYBRID,
    WORK_MODE_OFFICE,
    REGION_WORLDWIDE,
    REGION_EUROPE,
    REGION_POLAND,
    REGION_OTHER_ONLY,
    CONTRACT_B2B,
    CONTRACT_EMPLOYMENT,
    CONTRACT_OTHER,
    LEVEL_C1_PLUS,
    LEVEL_B2,
    LEVEL_UP_TO_B1,
    LEVEL_REQUIRED_NO_LEVEL,
    LEVEL_NICE_TO_HAVE,
    LEVEL_NONE,
    WORKLOAD_FULL_TIME,
    WORKLOAD_PART_TIME,
    WORKLOAD_EITHER,
    EXCLUSIVITY_RESTRICTED,
    EXCLUSIVITY_ALLOWED,
    PERIOD_HOUR,
    PERIOD_DAY,
    PERIOD_MONTH,
    PERIOD_YEAR,
    ;

    /** The name of the text in `strings.xml`. */
    val key: String get() = name.lowercase()
}
