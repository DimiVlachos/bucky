package app.buckykeys.keyboard.ime.layout

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class BuiltInLayoutsTest {

    private fun asset(id: String): String = File("src/main/assets/layouts/$id.json").readText()

    @Test
    fun `the pc full asset matches the fallback layout`() {
        assertEquals(
            FallbackLayout.pcFullEnUs,
            LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_EN_US)).getOrThrow(),
        )
    }

    @Test
    fun `holding a offers the polish a with ogonek on every latin layout`() {
        val latin =
            listOf("pc_full", "pc_hk", "compact").flatMap { kind ->
                listOf("en_us", "et", "fi").map { "${kind}_$it" }
            }
        for (id in latin) {
            val keys = LayoutParser.parse(asset(id)).getOrThrow().rows.flatMap { it.keys }
            val a = keys.first { it.def is KeyDef.Char && (it.def as KeyDef.Char).primary == "a" }
            val alternates = (a.def as KeyDef.Char).alternates.map { (it as KeyDef.Char).primary }
            assertEquals(id, "ą", alternates.last())
        }
    }

    private val polishLetters =
        mapOf(
            "a" to "ą",
            "c" to "ć",
            "e" to "ę",
            "l" to "ł",
            "n" to "ń",
            "o" to "ó",
            "s" to "ś",
            "z" to "ż",
            "x" to "ź",
        )

    private fun polishChars(id: String): Map<String, KeyDef.Char> =
        LayoutParser.parse(asset(id))
            .getOrThrow()
            .rows
            .flatMap { it.keys }
            .mapNotNull { it.def as? KeyDef.Char }
            .associateBy { it.primary }

    @Test
    fun `holding a letter on a polish layout offers its polish letter right after the capital`() {
        listOf(
                BuiltInLayouts.PC_FULL_PL,
                BuiltInLayouts.PC_HK_PL,
                BuiltInLayouts.COMPACT_PL,
            )
            .forEach { id ->
                val chars = polishChars(id)
                polishLetters.forEach { (letter, polish) ->
                    val alternates =
                        chars.getValue(letter).alternates.map { (it as KeyDef.Char).primary }
                    val afterCapital = alternates.dropWhile { it != letter.uppercase() }.drop(1)
                    assertEquals("$id $letter", polish, afterCapital.first())
                }
            }
    }

    @Test
    fun `holding z on a polish layout offers the dot above before the acute`() {
        listOf(BuiltInLayouts.PC_FULL_PL, BuiltInLayouts.PC_HK_PL, BuiltInLayouts.COMPACT_PL)
            .forEach { id ->
                val alternates = polishChars(id).getValue("z").alternates
                assertEquals(
                    id,
                    listOf("Z", "ż", "ź"),
                    alternates.take(3).map { (it as KeyDef.Char).primary },
                )
            }
    }

    @Test
    fun `the polish full and classic layouts mark the polish letter as alt gr`() {
        listOf(BuiltInLayouts.PC_FULL_PL, BuiltInLayouts.PC_HK_PL).forEach { id ->
            val chars = polishChars(id)
            polishLetters.forEach { (letter, polish) ->
                assertEquals("$id $letter", polish, chars.getValue(letter).altGr)
            }
        }
    }

    @Test
    fun `the polish layouts say polski on the space bar and keep their own id`() {
        mapOf(
                BuiltInLayouts.PC_FULL_PL to "pc_full_pl",
                BuiltInLayouts.PC_HK_PL to "pc_hk_pl",
                BuiltInLayouts.COMPACT_PL to "compact_pl",
            )
            .forEach { (assetId, id) ->
                val layout = LayoutParser.parse(asset(assetId)).getOrThrow()
                assertEquals(id, layout.id)
                assertEquals(id, "Polski", layout.language)
            }
    }

    @Test
    fun `a layout that parses is used as it is`() {
        val json = asset(BuiltInLayouts.PC_FULL_EN_US).replace("PC Full (US)", "From the asset")

        assertEquals("From the asset", BuiltInLayouts.loadOrFallback { json }.name)
    }

    @Test
    fun `an optional layout that fails to parse is missing, not the english fallback`() {
        assertEquals(null, BuiltInLayouts.loadOrNull { """{ "id": """ })
    }

    @Test
    fun `an optional layout that cannot be read is missing`() {
        assertEquals(null, BuiltInLayouts.loadOrNull { throw IOException("layouts/pc_hk_el.json") })
    }

    @Test
    fun `an optional layout that parses is used as it is`() {
        assertEquals("pc_hk_el", BuiltInLayouts.loadOrNull { asset(BuiltInLayouts.PC_HK_EL) }?.id)
    }

    @Test
    fun `a layout that fails to parse falls back to the built-in layout`() {
        assertEquals(FallbackLayout.pcFullEnUs, BuiltInLayouts.loadOrFallback { """{ "id": """ })
    }

    @Test
    fun `a missing asset falls back to the built-in layout`() {
        assertEquals(
            FallbackLayout.pcFullEnUs,
            BuiltInLayouts.loadOrFallback { throw IOException("layouts/pc_full_en_us.json") },
        )
    }

    @Test
    fun `the greek layout parses`() {
        assertEquals(
            "pc_full_el",
            LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_EL)).getOrThrow().id,
        )
    }

    @Test
    fun `the greek layout keeps every key of the english one in place`() {
        val en = LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_EN_US)).getOrThrow()
        val el = LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_EL)).getOrThrow()
        assertEquals(
            en.rows.map { row -> row.keys.map { it.width } },
            el.rows.map { row -> row.keys.map { it.width } },
        )
        en.rows.zip(el.rows).forEach { (enRow, elRow) ->
            enRow.keys.zip(elRow.keys).forEach { (enKey, elKey) ->
                val enDef = enKey.def
                val elDef = elKey.def
                val latin =
                    when (elDef) {
                        is KeyDef.Char -> elDef.latin ?: elDef.primary
                        is KeyDef.Dead -> elDef.latin
                        else -> null
                    }
                if (enDef is KeyDef.Char) assertEquals(elKey.label, enDef.primary, latin)
                else assertEquals(enDef, elDef)
            }
        }
    }

    @Test
    fun `every greek vowel composes with the tonos`() {
        val el = LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_EL)).getOrThrow()
        val chars =
            el.rows
                .flatMap { it.keys }
                .mapNotNull { it.def as? KeyDef.Char }
                .associateBy { it.primary }
        mapOf("α" to "ά", "ε" to "έ", "η" to "ή", "ι" to "ί", "ο" to "ό", "υ" to "ύ", "ω" to "ώ")
            .forEach { (vowel, accented) ->
                assertEquals(vowel, accented, chars.getValue(vowel).composed["΄"])
            }
        assertEquals("ϊ", chars.getValue("ι").composed["¨"])
        assertEquals("Ϋ", chars.getValue("υ").composedShifted["¨"])
    }

    @Test
    fun `every greek capital vowel composes with the tonos and the dialytika`() {
        val chars = greekChars()
        mapOf("α" to "Ά", "ε" to "Έ", "η" to "Ή", "ι" to "Ί", "ο" to "Ό", "υ" to "Ύ", "ω" to "Ώ")
            .forEach { (vowel, accented) ->
                assertEquals(vowel, accented, chars.getValue(vowel).composedShifted["΄"])
            }
        assertEquals("ϋ", chars.getValue("υ").composed["¨"])
        assertEquals("Ϊ", chars.getValue("ι").composedShifted["¨"])
        assertEquals("Ϋ", chars.getValue("υ").composedShifted["¨"])
    }

    @Test
    fun `greek epsilon offers the euro sign on long press`() {
        assertEquals(
            listOf(KeyDef.Char("έ", "Έ"), KeyDef.Char("€", "€")),
            greekChars().getValue("ε").alternates,
        )
    }

    @Test
    fun `every estonian row spans fifteen units`() {
        estonian().rows.forEachIndexed { index, row ->
            assertEquals("row $index", 15.0, row.keys.sumOf { it.width.toDouble() }, 0.001)
        }
    }

    @Test
    fun `the estonian letters send their us key with ctrl`() {
        val chars = estonianChars()
        mapOf("ü" to "[", "õ" to "]", "ö" to ";", "ä" to "'").forEach { (letter, latin) ->
            assertEquals(letter, latin, chars.getValue(letter).latin)
        }
    }

    @Test
    fun `every estonian altgr symbol is the first long press after the shifted symbol`() {
        val firstAlternates =
            estonianChars().values.mapNotNull { key ->
                key.alternates
                    .filterIsInstance<KeyDef.Char>()
                    .firstOrNull { it.primary != key.shifted }
                    ?.primary
            }
        listOf("@", "£", "$", "€", "{", "[", "]", "}", "\\", "|", "š", "ž").forEach {
            assertEquals(it, true, it in firstAlternates)
        }
    }

    @Test
    fun `holding a key on a latin pc layout types its shifted character`() {
        listOf(
                BuiltInLayouts.PC_FULL_EN_US,
                BuiltInLayouts.PC_FULL_ET,
                BuiltInLayouts.PC_FULL_FI,
                BuiltInLayouts.PC_FULL_PL,
                BuiltInLayouts.PC_HK_EN_US,
                BuiltInLayouts.PC_HK_ET,
                BuiltInLayouts.PC_HK_FI,
                BuiltInLayouts.PC_HK_PL,
            )
            .forEach { id ->
                LayoutParser.parse(asset(id))
                    .getOrThrow()
                    .rows
                    .flatMap { it.keys }
                    .mapNotNull { it.def as? KeyDef.Char }
                    .filter { it.alternates.isNotEmpty() }
                    .forEach { key ->
                        assertEquals(
                            "$id ${key.primary}",
                            key.shifted,
                            (key.alternates.first() as? KeyDef.Char)?.primary,
                        )
                    }
            }
    }

    @Test
    fun `estonian and finnish letters mark their alt gr character`() {
        val expected = mapOf("e" to "€", "s" to "š", "z" to "ž")
        listOf(
                BuiltInLayouts.PC_FULL_ET,
                BuiltInLayouts.PC_HK_ET,
                BuiltInLayouts.PC_FULL_FI,
                BuiltInLayouts.PC_HK_FI,
            )
            .forEach { id ->
                val chars =
                    LayoutParser.parse(asset(id))
                        .getOrThrow()
                        .rows
                        .flatMap { it.keys }
                        .mapNotNull { it.def as? KeyDef.Char }
                        .associateBy { it.primary }
                expected.forEach { (letter, altGr) ->
                    assertEquals("$id $letter", altGr, chars.getValue(letter).altGr)
                }
                if (id.endsWith("_et")) assertEquals(id, "§", chars.getValue("õ").altGr)
            }
    }

    @Test
    fun `the estonian caron and tilde dead keys compose the estonian letters`() {
        val chars = estonianChars()
        assertEquals("š", chars.getValue("s").composed["ˇ"])
        assertEquals("Ž", chars.getValue("z").composedShifted["ˇ"])
        assertEquals("õ", chars.getValue("o").composed["~"])
    }

    @Test
    fun `the estonian number row keeps every f key on fn`() {
        val numberRow = estonian().rows.first().keys
        assertEquals(
            (1..12).map { KeyDef.Special(KeyCode.valueOf("F$it")) },
            numberRow.mapNotNull { it.fn },
        )
    }

    @Test
    fun `every finnish row spans fifteen units`() {
        finnish().rows.forEachIndexed { index, row ->
            assertEquals("row $index", 15.0, row.keys.sumOf { it.width.toDouble() }, 0.001)
        }
    }

    @Test
    fun `the finnish letters send their us key with ctrl`() {
        val chars = finnishChars()
        mapOf("å" to "[", "ö" to ";", "ä" to "'").forEach { (letter, latin) ->
            assertEquals(letter, latin, chars.getValue(letter).latin)
        }
    }

    @Test
    fun `every finnish altgr symbol is the first long press after the shifted symbol`() {
        val firstAlternates =
            finnishChars().values.mapNotNull { key ->
                key.alternates
                    .filterIsInstance<KeyDef.Char>()
                    .firstOrNull { it.primary != key.shifted }
                    ?.primary
            }
        listOf("@", "£", "$", "€", "{", "[", "]", "}", "\\", "|", "~").forEach {
            assertEquals(it, true, it in firstAlternates)
        }
    }

    @Test
    fun `the finnish diaeresis and circumflex dead key composes`() {
        val chars = finnishChars()
        assertEquals("ü", chars.getValue("u").composed["¨"])
        assertEquals("Ê", chars.getValue("e").composedShifted["^"])
    }

    private fun finnish(): Layout =
        LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_FI)).getOrThrow()

    private fun finnishChars(): Map<String, KeyDef.Char> =
        finnish()
            .rows
            .flatMap { it.keys }
            .mapNotNull { it.def as? KeyDef.Char }
            .associateBy {
                it.primary
            }

    private fun estonian(): Layout =
        LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_ET)).getOrThrow()

    private fun estonianChars(): Map<String, KeyDef.Char> =
        estonian()
            .rows
            .flatMap { it.keys }
            .mapNotNull { it.def as? KeyDef.Char }
            .associateBy {
                it.primary
            }

    private fun greekChars(): Map<String, KeyDef.Char> =
        LayoutParser.parse(asset(BuiltInLayouts.PC_FULL_EL))
            .getOrThrow()
            .rows
            .flatMap { it.keys }
            .mapNotNull { it.def as? KeyDef.Char }
            .associateBy { it.primary }
}
