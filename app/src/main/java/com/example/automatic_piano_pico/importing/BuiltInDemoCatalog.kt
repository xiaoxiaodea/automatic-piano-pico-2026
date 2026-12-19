package com.example.automatic_piano_pico.importing

data class BuiltInDemoPiece(
    val assetName: String,
    val title: String,
    val durationSeconds: Double,
    val noteCount: Int,
    val replacesAsset: String? = null,
    val credit: String? = null,
)

object BuiltInDemoCatalog {
    private val studyPieces: List<BuiltInDemoPiece> =
        listOf(
            BuiltInDemoPiece(
                assetName = "demo_scale.performance.json",
                title = "Morning Steps · Scale Study",
                durationSeconds = 12.0,
                noteCount = 28,
            ),
            BuiltInDemoPiece(
                assetName = "demo_chords.performance.json",
                title = "Warm Lights · Chord Study",
                durationSeconds = 16.0,
                noteCount = 36,
            ),
            BuiltInDemoPiece(
                assetName = "demo_arpeggio.performance.json",
                title = "Quiet Motion · Two-Hand Study",
                durationSeconds = 24.0,
                noteCount = 60,
            ),
            BuiltInDemoPiece(
                assetName = "demo_clockwork_frontier.performance.json",
                title = "Clockwork Frontier · Original Piano Theme",
                durationSeconds = 38.4,
                noteCount = 96,
            ),
        )

    // The library and lectern use this order regardless of which import worker finishes first.
    val publicDomainPieces: List<BuiltInDemoPiece> =
        listOf(
            BuiltInDemoPiece(
                assetName = "demo_swan_lake.performance.json",
                title = "Swan Lake Theme · Pyotr Ilyich Tchaikovsky",
                durationSeconds = 64.8,
                noteCount = 326,
            ),
            BuiltInDemoPiece(
                assetName = "demo_ode_to_joy.performance.json",
                title = "Ode to Joy · Ludwig van Beethoven",
                durationSeconds = 29.142857142857142,
                noteCount = 123,
            ),
            BuiltInDemoPiece(
                assetName = "demo_canon_in_d.performance.json",
                title = "Canon in D · Johann Pachelbel",
                durationSeconds = 244.8,
                noteCount = 1589,
            ),
            BuiltInDemoPiece(
                assetName = "demo_the_entertainer.performance.json",
                title = "The Entertainer · Scott Joplin",
                durationSeconds = 303.5,
                noteCount = 2859,
            ),
            BuiltInDemoPiece(
                assetName = "demo_clair_de_lune.performance.json",
                title = "Clair de Lune · Claude Debussy",
                durationSeconds = 273.52513678124643,
                noteCount = 1720,
            ),
            BuiltInDemoPiece(
                assetName = "demo_moonlight_sonata_1.performance.json",
                title = "Moonlight Sonata I · Ludwig van Beethoven",
                durationSeconds = 376.36363636364064,
                noteCount = 1168,
            ),
            BuiltInDemoPiece(
                assetName = "demo_nocturne_op9_no2.performance.json",
                title = "Nocturne Op. 9 No. 2 · Frédéric Chopin",
                durationSeconds = 104.72727272727273,
                noteCount = 482,
            ),
            BuiltInDemoPiece(
                assetName = "demo_rondo_alla_turca.performance.json",
                title = "Rondo alla Turca · Wolfgang Amadeus Mozart",
                durationSeconds = 223.3125,
                noteCount = 2860,
            ),
            BuiltInDemoPiece(
                assetName = "demo_maple_leaf_rag.performance.json",
                title = "Maple Leaf Rag · Scott Joplin",
                durationSeconds = 161.13,
                noteCount = 2566,
                replacesAsset = "demo_gymnopedie_no_1.performance.json",
            ),
            BuiltInDemoPiece(
                assetName = "demo_bach_prelude_c_major.performance.json",
                title = "Prelude in C Major, BWV 846 · J. S. Bach",
                durationSeconds = 119.14015151515152,
                noteCount = 533,
            ),
            BuiltInDemoPiece(
                assetName = "demo_fur_elise.performance.json",
                title = "Für Elise · Ludwig van Beethoven",
                durationSeconds = 33.0,
                noteCount = 104,
            ),
            BuiltInDemoPiece(
                assetName = "demo_flight_of_the_bumblebee.performance.json",
                title = "Flight of the Bumblebee · Nikolai Rimsky-Korsakov",
                durationSeconds = 83.54166666666667,
                noteCount = 1139,
            ),
            BuiltInDemoPiece(
                assetName = "demo_pathetique.performance.json",
                title = "Pathétique Sonata, Op. 13 · Ludwig van Beethoven",
                durationSeconds = 954.57575758,
                noteCount = 9795,
            ),
            BuiltInDemoPiece(
                assetName = "demo_mozart_variations_k265.performance.json",
                title = "Twelve Variations, K. 265 · Wolfgang Amadeus Mozart",
                durationSeconds = 687.4999999999968,
                noteCount = 6344,
            ),
            BuiltInDemoPiece(
                assetName = "demo_chopin_ballade_no_1.performance.json",
                title = "Ballade No. 1 in G Minor, Op. 23 · Frédéric Chopin",
                durationSeconds = 657.9507148547211,
                noteCount = 5038,
            ),
            BuiltInDemoPiece(
                assetName = "demo_bach_toccata_fugue_d_minor.performance.json",
                title = "Toccata and Fugue in D Minor, BWV 565 · J. S. Bach",
                durationSeconds = 445.7906426818153,
                noteCount = 4096,
            ),
        )

    val popPieces: List<BuiltInDemoPiece> =
        listOf(
            BuiltInDemoPiece(
                assetName = "demo_unity.performance.json",
                title = "Unity · TheFatRat",
                durationSeconds = 230.7657143,
                noteCount = 2082,
                credit =
                    "Unity · TheFatRat　自动钢琴改编版\n" +
                        "https://www.newgrounds.com/audio/listen/621134\n" +
                        "CC BY 3.0　https://creativecommons.org/licenses/by/3.0/",
            ),
            BuiltInDemoPiece(
                assetName = "demo_wellerman.performance.json",
                title = "Wellerman · Traditional",
                durationSeconds = 221.4461538,
                noteCount = 1676,
            ),
            BuiltInDemoPiece(
                assetName = "demo_songbie.performance.json",
                title = "Songbie · John P. Ordway",
                durationSeconds = 214.6105263,
                noteCount = 923,
            ),
            BuiltInDemoPiece(
                assetName = "demo_last_train.performance.json",
                title = "Last Train · AutoPiano",
                durationSeconds = 210.4754717,
                noteCount = 1880,
            ),
        )

    val programPieces = publicDomainPieces + popPieces
    val pieces: List<BuiltInDemoPiece> = studyPieces + programPieces

    private val program = programPieces.withIndex().associateBy {
        AndroidFolderAccessManager.ASSET_PREFIX + it.value.assetName
    }

    fun programIndex(documentUri: String): Int? = program[documentUri]?.index

    fun replacedUri(documentUri: String): String? =
        program[documentUri]?.value?.replacesAsset?.let { AndroidFolderAccessManager.ASSET_PREFIX + it }

    private val chineseTitles: Map<String, String> =
        mapOf(
            "Morning Steps · Scale Study" to "晨间阶梯 · 音阶练习",
            "Warm Lights · Chord Study" to "暖光 · 和弦练习",
            "Quiet Motion · Two-Hand Study" to "静谧流动 · 双手练习",
            "Clockwork Frontier · Original Piano Theme" to "发条边境 · 原创钢琴主题",
            "Für Elise · Ludwig van Beethoven" to "致爱丽丝 · 路德维希·范·贝多芬",
            "Rondo alla Turca · Wolfgang Amadeus Mozart" to
                "土耳其进行曲 · 沃尔夫冈·阿马德乌斯·莫扎特",
            "Prelude in C Major, BWV 846 · J. S. Bach" to
                "C大调前奏曲 BWV 846 · 约翰·塞巴斯蒂安·巴赫",
            "Flight of the Bumblebee · Nikolai Rimsky-Korsakov" to
                "野蜂飞舞 · 尼古拉·里姆斯基-科萨科夫",
            "Maple Leaf Rag · Scott Joplin" to "枫叶拉格 · 斯科特·乔普林",
            "Moonlight Sonata I · Ludwig van Beethoven" to
                "月光奏鸣曲 第一乐章 · 路德维希·范·贝多芬",
            "Nocturne Op. 9 No. 2 · Frédéric Chopin" to
                "降E大调夜曲 Op. 9 No. 2 · 弗雷德里克·肖邦",
            "Clair de Lune · Claude Debussy" to "月光 · 克洛德·德彪西",
            "The Entertainer · Scott Joplin" to "演艺人 · 斯科特·乔普林",
            "Canon in D · Johann Pachelbel" to "D大调卡农 · 约翰·帕赫贝尔",
            "Swan Lake Theme · Pyotr Ilyich Tchaikovsky" to
                "天鹅湖主题 · 彼得·伊里奇·柴可夫斯基",
            "Ode to Joy · Ludwig van Beethoven" to
                "欢乐颂 · 路德维希·范·贝多芬",
            "Pathétique Sonata, Op. 13 · Ludwig van Beethoven" to
                "悲怆奏鸣曲（全三乐章） · 路德维希·范·贝多芬",
            "Twelve Variations, K. 265 · Wolfgang Amadeus Mozart" to
                "小星星变奏曲 K. 265 · 沃尔夫冈·阿马德乌斯·莫扎特",
            "Ballade No. 1 in G Minor, Op. 23 · Frédéric Chopin" to
                "G小调第一叙事曲 Op. 23 · 弗雷德里克·肖邦",
            "Toccata and Fugue in D Minor, BWV 565 · J. S. Bach" to
                "D小调托卡塔与赋格 BWV 565 · 约翰·塞巴斯蒂安·巴赫",
            "Unity · TheFatRat" to "Unity · TheFatRat / 电子流行",
            "Wellerman · Traditional" to "Wellerman（水手之歌） · 传统曲调 / 流行摇滚",
            "Songbie · John P. Ordway" to "送别 · 约翰·奥德威 / 抒情流行",
            "Last Train · AutoPiano" to "末班地铁 · AutoPiano 原创 / 都市流行",
        )

    fun displayTitle(title: String): String = chineseTitles[title] ?: title
}
