package com.nogogi.app.analyzer

import com.nogogi.app.storage.CustomDictionaryStore
import com.nogogi.app.storage.CustomDictionaryStore.Companion.sortedEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class IngredientAnalyzerTest {

    private lateinit var dictionaryJsons: List<String>
    private lateinit var analyzer: IngredientAnalyzer

    @Before
    fun setUp() {
        val dir = File("src/main/assets/dictionaries").takeIf { it.isDirectory }
            ?: File("app/src/main/assets/dictionaries")
        dictionaryJsons = dir.listFiles { f -> f.extension == "json" }
            .orEmpty()
            .sortedBy { it.name }
            .map { it.readText() }
        analyzer = IngredientAnalyzer.fromJsonFiles(dictionaryJsons)
    }

    @Test
    fun `vegetarian snack with egg milk and facility trace disclaimer is vegetarian-safe with DAIRY_EGG flags`() {
        val lines = listOf(
            OcrLine(0, "원재료명: 밀가루(밀:미국산), 설탕, 팜유, 우유, 계란, 코코아분말, 소금", null),
            OcrLine(1, "알레르기 유발물질: 밀, 대두, 우유, 계란 함유", null),
            OcrLine(2, "• 이 제품은 돼지고기, 쇠고기, 닭고기, 새우, 오징어를", null),
            OcrLine(3, "사용한 제품과 같은 제조시설에서 제조하고 있습니다.", null)
        )

        val result = analyzer.analyze(lines)
        assertEquals(FlagCategory.DAIRY_EGG, result.status)
        assertTrue(result.isVegetarianSafe)
        assertFalse(result.isVeganSafe)
        assertEquals(0, result.meatCount)
        assertEquals(0, result.fishCount)
        assertEquals(0, result.cautionCount)
        assertTrue(result.dairyEggCount >= 2)
        assertEquals(setOf(2, 3), result.ignoredFacilityLines)
    }

    @Test
    fun `plant-based compounds do not false positive for any category`() {
        val lines = listOf(
            OcrLine(0, "원재료명: 콩고기, 다시마육수, 두유, 땅콩버터, 코코넛밀크, 비건치즈, 꿀고구마, 햄프씨드", null),
            OcrLine(1, "맛있게 드세요! 얼굴처럼 동그란 고구마칩", null),
            OcrLine(2, "1회 제공량 30g, 영양정보, 소금, 양파, 채소", null)
        )

        val result = analyzer.analyze(lines)
        assertEquals(FlagCategory.SAFE, result.status)
        assertTrue(result.isVeganSafe)
        assertTrue("Unexpected matches: ${result.matches}", result.matches.isEmpty())
    }

    @Test
    fun `pork is MEAT and shrimp is FISH`() {
        val lines = listOf(
            OcrLine(0, "원재료명: 정제수, 돼지고기(국산), 배추, 두부, 새우젓, 마늘", null)
        )

        val result = analyzer.analyze(lines)
        assertEquals(FlagCategory.MEAT, result.status)
        assertEquals(1, result.meatCount)
        assertEquals(1, result.fishCount)
        assertTrue(result.matches.any { it.matchedText == "돼지고기" && it.flag == FlagCategory.MEAT })
        assertTrue(result.matches.any { it.matchedText == "새우젓" && it.flag == FlagCategory.FISH })
    }

    @Test
    fun `broth and gelatin are CAUTION not MEAT or FISH`() {
        val lines = listOf(
            OcrLine(0, "원재료명: 정제수, 멸치육수, 젤라틴, 설탕, 다시마", null)
        )

        val result = analyzer.analyze(lines)
        assertEquals(FlagCategory.CAUTION, result.status)
        assertEquals(0, result.meatCount)
        assertEquals(0, result.fishCount)
        assertEquals(2, result.cautionCount)
    }

    @Test
    fun `single syllable seafood allergens match as FISH`() {
        val lines = listOf(
            OcrLine(0, "알레르기 유발물질: 대두, 밀, 게, 굴 함유", null)
        )

        val result = analyzer.analyze(lines)
        assertEquals(FlagCategory.FISH, result.status)
        assertEquals(2, result.fishCount)
    }

    @Test
    fun `Korean restaurant menu separates MEAT FISH and CAUTION dishes`() {
        val lines = listOf(
            OcrLine(0, "김치찌개 9,000원", null),
            OcrLine(1, "해물파전 14,000원", null),
            OcrLine(2, "산채비빔밥 10,000원", null),
            OcrLine(3, "감자탕 11,000원", null)
        )

        val result = analyzer.analyze(lines)
        val byLine = result.matches.associateBy { it.lineIndex }
        assertEquals(FlagCategory.CAUTION, byLine[0]?.flag)
        assertEquals(FlagCategory.FISH, byLine[1]?.flag)
        assertEquals(null, byLine[2])
        assertEquals(FlagCategory.MEAT, byLine[3]?.flag)
    }

    @Test
    fun `english translation fallback catches unlisted Korean terms as CAUTION`() {
        val lines = listOf(
            OcrLine(0, "특수부위구이", null, translatedEn = "Grilled special pork cuts"),
            OcrLine(1, "버섯전골", null, translatedEn = "Mushroom vegetable broth hotpot")
        )

        val result = analyzer.analyze(lines)
        assertEquals(FlagCategory.CAUTION, result.status)
        assertEquals(1, result.matches.size)
        assertTrue(result.matches[0].fromTranslationFallback)
    }

    @Test
    fun `direct English labels separate MEAT FISH CAUTION DAIRY_EGG and ignore traces`() {
        val lines = listOf(
            OcrLine(0, "Ingredients: Pork, salmon, anchovy broth, gelatin, milk, eggs, oyster mushrooms, cocoa butter.", null),
            OcrLine(1, "May contain traces of beef and shrimp.", null)
        )
        val result = analyzer.analyze(lines)
        assertEquals(FlagCategory.MEAT, result.status)
        assertEquals(1, result.meatCount)
        assertEquals(1, result.fishCount)
        assertEquals(2, result.cautionCount)
        assertEquals(2, result.dairyEggCount)
        assertEquals(setOf(1), result.ignoredFacilityLines)
    }

    @Test
    fun `French Spanish German labels separate MEAT FISH CAUTION DAIRY_EGG accurately`() {
        val french = listOf(
            OcrLine(0, "Ingrédients : Pâte feuilletée, viande de bœuf, saumon, gélatine, œufs, lait, beurre de cacao.", null),
            OcrLine(1, "Peut contenir des traces de porc et crustacés.", null)
        )
        val fr = analyzer.analyze(french)
        assertEquals(1, fr.meatCount)
        assertEquals(1, fr.fishCount)
        assertEquals(1, fr.cautionCount)
        assertEquals(2, fr.dairyEggCount)
        assertEquals(setOf(1), fr.ignoredFacilityLines)

        val spanish = listOf(
            OcrLine(0, "Ingredientes: jamón, atún, caldo de pollo, queso.", null)
        )
        val es = analyzer.analyze(spanish)
        assertEquals(1, es.meatCount)
        assertEquals(1, es.fishCount)
        assertEquals(1, es.cautionCount)
        assertEquals(1, es.dairyEggCount)

        val german = listOf(
            OcrLine(0, "Zutaten: Schweinefleisch, Lachs, Rinderbrühe, Hühnerei, Gemüsebrühe, Austernpilze, Milchsäure.", null),
            OcrLine(1, "Kann Spuren von Fisch enthalten.", null)
        )
        val de = analyzer.analyze(german)
        assertEquals(1, de.meatCount)
        assertEquals(1, de.fishCount)
        assertEquals(1, de.cautionCount)
        assertEquals(1, de.dairyEggCount)
        assertEquals(setOf(1), de.ignoredFacilityLines)
    }

    @Test
    fun `Japanese labels and menus separate MEAT FISH CAUTION DAIRY_EGG and ignore safe compounds`() {
        val safeWithDairy = listOf(
            OcrLine(0, "原材料名：魚沼産うるち米、大豆ミート、昆布だし、果肉、乳化剤、豆乳、卵、乳成分", null),
            OcrLine(1, "※本品製造工場ではえび・かに・豚肉を含む製品を生産しています。", null)
        )
        val snack = analyzer.analyze(safeWithDairy)
        assertTrue(snack.isVegetarianSafe)
        assertEquals(FlagCategory.DAIRY_EGG, snack.status)
        assertEquals(2, snack.dairyEggCount)
        assertEquals(setOf(1), snack.ignoredFacilityLines)

        val izakaya = listOf(
            OcrLine(0, "とんかつ定食 1200円", null),
            OcrLine(1, "たこ焼き 600円", null),
            OcrLine(2, "味噌汁 200円", null),
            OcrLine(3, "かき氷 500円", null)
        )
        val menu = analyzer.analyze(izakaya)
        val byLine = menu.matches.associateBy { it.lineIndex }
        assertEquals(FlagCategory.MEAT, byLine[0]?.flag)
        assertEquals(FlagCategory.FISH, byLine[1]?.flag)
        assertEquals(FlagCategory.CAUTION, byLine[2]?.flag)
        assertEquals(null, byLine[3])
    }

    @Test
    fun `custom dictionary adds new words overrides built-in terms whitelists safe terms and roundtrips JSON`() {
        val customEntries = listOf(
            CustomEntry("1", "특제어묵", "Special local fish cake", EntryLanguage.KOREAN, FlagCategory.FISH, 100L),
            CustomEntry("2", "guanciale", "Cured pork cheek", EntryLanguage.OTHER, FlagCategory.MEAT, 300L),
            CustomEntry("3", "김치", "My safe vegan kimchi", EntryLanguage.KOREAN, FlagCategory.SAFE, 200L),
            CustomEntry("4", "トビコ", "Flying fish roe", EntryLanguage.JAPANESE, FlagCategory.FISH, 400L)
        )

        val customAnalyzer = IngredientAnalyzer.fromJsonFiles(dictionaryJsons, customEntries)
        val res = customAnalyzer.analyze(
            listOf(
                OcrLine(0, "김치, 특제어묵", null),
                OcrLine(1, "Pasta with guanciale and トビコ", null)
            )
        )
        assertEquals(1, res.meatCount)
        assertEquals(2, res.fishCount)
        assertEquals(0, res.cautionCount) // 김치 whitelisted via custom SAFE entry!
        assertTrue(res.matches.any { it.matchedText == "guanciale" && it.english == "Cured pork cheek" })
        assertTrue(res.matches.any { it.matchedText == "トビコ" && it.flag == FlagCategory.FISH })

        // Verify sorting: language -> category (Meat>Fish>Warn>Dairy>Safe) -> most recent first
        val extra = listOf(
            CustomEntry("a", "old_meat", "", EntryLanguage.KOREAN, FlagCategory.MEAT, 10L),
            CustomEntry("b", "new_meat", "", EntryLanguage.KOREAN, FlagCategory.MEAT, 50L),
            CustomEntry("c", "fr_fish", "", EntryLanguage.FRENCH, FlagCategory.FISH, 999L),
            CustomEntry("d", "ko_dairy", "", EntryLanguage.KOREAN, FlagCategory.DAIRY_EGG, 500L)
        )
        val sorted = extra.sortedEntries()
        assertEquals(listOf("b", "a", "d", "c"), sorted.map { it.id })

        // Verify JSON export / import round-trip
        val json = CustomDictionaryStore.toJson(customEntries)
        val parsed = CustomDictionaryStore.parseJson(json)
        assertEquals(customEntries.size, parsed.size)
        assertEquals(customEntries[1].word, parsed[1].word)
        assertEquals(customEntries[1].category, parsed[1].category)
    }
}
