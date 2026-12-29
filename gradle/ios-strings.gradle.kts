import groovy.json.JsonGenerator
import groovy.json.JsonOutput
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.NodeList
import javax.xml.parsers.DocumentBuilderFactory

// Both apps say the same words, and they are in one place: the `strings.xml` of Android (ADR-039).

/** Makes a String Catalog for Xcode. Whether every text is translated, the tests of :client check. */
@CacheableTask
abstract class IosStrings : DefaultTask() {
    /** A text of a later file takes the place of the one with the same name. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val english: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val russian: ConfigurableFileCollection

    @get:OutputFile
    abstract val catalog: RegularFileProperty

    @TaskAction
    fun write() {
        val sources = mapOf("en" to texts(english), "ru" to texts(russian))
        val strings =
            sources.values.flatMap { it.keys }.distinct().associateWith { name ->
                val common = sources.getValue("en")[name]?.takeIf { it.getAttribute("translatable") == "false" }
                buildMap {
                    // Xcode makes a Swift name for every text that nobody has found in the code.
                    put("extractionState", "manual")
                    if (common != null) put("shouldTranslate", false)
                    // iOS shows the name of a text that one of the languages does not have.
                    val texts = sources.mapValues { (_, texts) -> common ?: texts[name] }
                    put("localizations", texts.filterValues { it != null }.mapValues { convert(it.value!!) })
                }
            }
        val json = JsonGenerator.Options().disableUnicodeEscaping().build()
        val content = json.toJson(mapOf("sourceLanguage" to "en", "strings" to strings, "version" to "1.0"))
        catalog.get().asFile.writeText(JsonOutput.prettyPrint(content, true))
    }

    private fun texts(files: Iterable<File>): Map<String, Element> =
        files.map(::texts).fold(emptyMap()) { all, next -> all + next }

    private fun texts(file: File): Map<String, Element> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val texts = document.documentElement.childNodes.elements().groupBy { it.getAttribute("name") }
        // Android keeps <string> and <plurals> apart, a catalog does not.
        val repeated = texts.filterValues { it.size > 1 }.keys
        check(repeated.isEmpty()) { "Two texts of $file have the same name: $repeated" }
        return texts.mapValues { it.value.single() }
    }

    private fun convert(text: Element): Map<String, Any> =
        when (text.tagName) {
            "string" -> unit(text)
            "plurals" -> {
                val forms = text.childNodes.elements().associate { it.getAttribute("quantity") to unit(it) }
                mapOf("variations" to mapOf("plural" to forms))
            }
            else -> error("The iPhone has nothing like <${text.tagName}>")
        }

    private fun unit(text: Element) = mapOf("stringUnit" to mapOf("state" to "translated", "value" to value(text)))

    /** `%1$s` and `%1$,d` of Android are `%1$@` and `%1$lld` of iOS. There a number has its separators of thousands anyway. */
    private fun value(text: Element): String {
        val source = text.textContent.trim().replace(Regex("\\s+"), " ")
        val value =
            source
                .replace("\\n", "\n")
                .replace("\\'", "'")
                .replace("\\\"", "\"")
                .replace(Regex("%(\\d\\$)?,?d"), "%$1lld")
                .replace(Regex("%(\\d\\$)?s"), "%$1@")
        val isKnown = '\\' !in value && !source.startsWith('"') && !Regex("%(?!(\\d\\$)?(lld|@))").containsMatchIn(value)
        check(isKnown) { "This script does not know how to write it for the iPhone: $source" }
        return value
    }

    private fun NodeList.elements(): List<Element> =
        List(length, ::item).filter { it.nodeType == Node.ELEMENT_NODE }.map { it as Element }
}

val iosStrings =
    tasks.register<IosStrings>("iosStrings") {
        group = "build"
        description = "Makes the String Catalog of the iPhone out of the texts of Android."
        fun files(folder: String) =
            listOf("androidApp/src/main/res", "iosApp/Strings").map { rootProject.file("$it/$folder/strings.xml") }
        english.from(files("values"))
        russian.from(files("values-ru"))
        catalog = layout.buildDirectory.file("generated/strings/Localizable.xcstrings")
    }

tasks.withType<Test>().configureEach {
    inputs.files(iosStrings).withPathSensitivity(PathSensitivity.NONE)
}
