package com.example.automatic_piano_pico.importing

import com.example.automatic_piano_pico.domain.Hand
import com.example.automatic_piano_pico.domain.PerformanceParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInDemoCatalogTest {
    @Test
    fun everyCatalogEntryIsAValidTwoHandPerformanceAsset() {
        val parser = PerformanceParser()

        BuiltInDemoCatalog.pieces.forEach { demo ->
            val asset = assetFile(demo.assetName)
            val performance = parser.parse(asset.name, asset.readText(Charsets.UTF_8))

            assertEquals(demo.title, performance.title)
            assertEquals(demo.durationSeconds, performance.duration, 0.0001)
            assertEquals(demo.noteCount, performance.notes.size)
            assertTrue(performance.notes.any { it.hand == Hand.LEFT })
            assertTrue(performance.notes.any { it.hand == Hand.RIGHT })
        }
    }

    @Test
    fun catalogUsesUniqueAssetNamesAndTitles() {
        val pieces = BuiltInDemoCatalog.pieces

        assertEquals(24, pieces.size)
        assertEquals("野蜂飞舞 · 尼古拉·里姆斯基-科萨科夫",
            BuiltInDemoCatalog.displayTitle(BuiltInDemoCatalog.publicDomainPieces[11].title))
        assertEquals(16, BuiltInDemoCatalog.publicDomainPieces.size)
        assertEquals(pieces.size, pieces.map { it.assetName }.toSet().size)
        assertEquals(pieces.size, pieces.map { it.title }.toSet().size)
        assertTrue(BuiltInDemoCatalog.programPieces.all { it in pieces })
    }

    @Test
    fun popRollsFollowTheOriginalProgramAndCanBeFoundTogether() {
        val program = BuiltInDemoCatalog.programPieces
        assertEquals(BuiltInDemoCatalog.publicDomainPieces, program.take(16))
        assertEquals(BuiltInDemoCatalog.popPieces, program.drop(16))
        assertEquals(20, program.size)
        BuiltInDemoCatalog.popPieces.forEachIndexed { index, roll ->
            assertEquals(16 + index, BuiltInDemoCatalog.programIndex("asset://${roll.assetName}"))
            assertTrue(BuiltInDemoCatalog.displayTitle(roll.title).contains("流行"))
            assertTrue(roll.durationSeconds >= 210.0)
        }
        assertTrue(program[16].credit.orEmpty().contains("TheFatRat"))
        assertTrue(program[16].credit.orEmpty().contains("creativecommons.org/licenses/by/3.0/"))
    }

    @Test
    fun builtInTitlesHaveChineseDisplayNamesWithoutChangingUnknownTitles() {
        assertEquals(
            "D大调卡农 · 约翰·帕赫贝尔",
            BuiltInDemoCatalog.displayTitle("Canon in D · Johann Pachelbel"),
        )
        assertEquals(
            "用户导入曲目",
            BuiltInDemoCatalog.displayTitle("用户导入曲目"),
        )
    }

    @Test
    fun slotNineReplacesOnlyTheBundledSatieScore() {
        val roll = BuiltInDemoCatalog.publicDomainPieces[8]
        val uri = "asset://${roll.assetName}"
        assertEquals("Maple Leaf Rag · Scott Joplin", roll.title)
        assertEquals(8, BuiltInDemoCatalog.programIndex(uri))
        assertEquals("asset://demo_gymnopedie_no_1.performance.json", BuiltInDemoCatalog.replacedUri(uri))
        assertTrue(BuiltInDemoCatalog.pieces.none { it.assetName == roll.replacesAsset })
        assertEquals(null, BuiltInDemoCatalog.replacedUri("content://scores/${roll.assetName}"))
        assertEquals(null, BuiltInDemoCatalog.programIndex("content://scores/${roll.assetName}"))
    }

    private fun assetFile(assetName: String): File =
        listOf(
            File("src/main/assets", assetName),
            File("app/src/main/assets", assetName),
        ).firstOrNull(File::isFile)
            ?: error("Missing built-in demo asset: $assetName")
}
