package com.jobhunter2.ios.presentation

import com.jobhunter2.analysis.ContractType
import com.jobhunter2.analysis.Criteria
import com.jobhunter2.analysis.Facts
import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.LanguageSkill
import com.jobhunter2.analysis.MAX_CV_LENGTH
import com.jobhunter2.analysis.MAX_NOTE_LENGTH
import com.jobhunter2.analysis.Period
import com.jobhunter2.analysis.StopFactor
import com.jobhunter2.analysis.VACANCY_TEXT_LENGTH
import com.jobhunter2.analysis.WorkMode
import com.jobhunter2.api.Vacancy
import com.jobhunter2.app.presentation.analysis.FactWords
import com.jobhunter2.app.presentation.analysis.Word
import com.jobhunter2.app.presentation.analysis.Words
import com.jobhunter2.app.presentation.analysis.label

/** One fact in words. Swift does not see the type of `ChoiceFact<T>.value`, so the words are ready here (ADR-036). */
data class FactLine(
    val field: Field,
    val title: String,
    val value: String,
    val isStated: Boolean,
    /** False when the server did not find the quote in the text. */
    val isConfirmed: Boolean,
    val quote: String,
)

data class StopLine(
    val fact: FactLine,
    val criterion: String,
)

/** The words of the common code in the language of the app, or in another one: the recruiter reads English (spec 003, FR-6). */
class PhoneWords(
    /** Finds a text by its key and puts the arguments into it. */
    private val text: (String, List<String>) -> String,
    private val number: (Double) -> String,
) {
    private val words =
        object : Words {
            override fun text(word: Word, vararg arguments: String) = text(word.key, arguments.toList())

            override fun number(value: Double) = this@PhoneWords.number(value)
        }
    private val facts = FactWords(words)

    fun facts(facts: Facts): List<FactLine> = Field.entries.map { line(facts, it) }

    fun stops(stops: List<StopFactor>, facts: Facts): List<StopLine> =
        stops.map { StopLine(line(facts, it.field), this.facts.criterion(it)) }

    fun questions(vacancy: Vacancy): List<String> = vacancy.questions.orEmpty().map(facts::question)

    fun criteria(criteria: Criteria): String = facts.criteria(criteria)

    fun label(mode: WorkMode): String = words.text(mode.label)

    fun label(contract: ContractType): String = words.text(contract.label)

    fun label(skill: LanguageSkill): String = words.text(skill.label)

    fun label(period: Period): String = words.text(period.label)

    private fun line(facts: Facts, field: Field): FactLine {
        val fact = facts[field]
        return FactLine(
            field,
            this.facts.field(field),
            this.facts.fact(facts, field),
            fact.isStated,
            fact.isConfirmed,
            fact.quote,
        )
    }
}

/** How long a text may be. The server checks it again. */
object Limits {
    val shortestVacancy: Int get() = VACANCY_TEXT_LENGTH.first
    val longestVacancy: Int get() = VACANCY_TEXT_LENGTH.last
    val cv: Int get() = MAX_CV_LENGTH
    val note: Int get() = MAX_NOTE_LENGTH
}
