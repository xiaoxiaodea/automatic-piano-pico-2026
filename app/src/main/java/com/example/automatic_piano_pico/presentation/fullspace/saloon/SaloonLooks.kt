package com.example.automatic_piano_pico.presentation.fullspace.saloon

/** The texture a material is painted with: a CC0 scan from the app assets or a painted texture. */
enum class SurfaceSource(
    /** Asset id under `assets/saloon/tex` for scans; null for packed finishes and procedural textures. */
    val scanId: String?,
    /** Packed diffuse, normal and roughness channels under `assets/saloon/finish`. */
    val finishId: String? = null,
) {
    FLOOR(SaloonSurfaces.FLOOR),
    PANELS(SaloonSurfaces.PANELS),
    WAINSCOT(SaloonSurfaces.WAINSCOT),
    ROOF(SaloonSurfaces.ROOF),
    ROSEWOOD(SaloonSurfaces.ROSEWOOD),
    WORN_CABINET(SaloonSurfaces.WORN_CABINET),
    LEATHER(SaloonSurfaces.LEATHER),
    TIN(null),
    WALLPAPER(null),
    METAL_WEAR(null, "alloy"),
    FELT(null),
    IVORY(null),
    VENEER(null, "case"),
    VENEER_TURNED(null, "turned"),
    CALFSKIN(null),
    ACTION_WOOD(null),
    ROLL_PAPER(null),
}

/**
 * How a lit material looks: its texture (or none), a tint multiplying the texture colour, a
 * fixed roughness when the texture's roughness map is not used, and how strongly its normal map
 * bends the light ([normalScale]; below 1 softens fine relief that sparkles at a distance).
 */
data class Look(
    val source: SurfaceSource?,
    val tint: Rgb,
    val roughness: Float? = null,
    val metallic: Float = 0f,
    val normalScale: Float = 1f,
)

/**
 * One table of every lit material's look, shared by the renderer ([SaloonMaterialLibrary]) and the
 * offline lightmap bake, so a baked wall is exactly the colour the live room would have been.
 * Materials without a look ([SaloonMaterial.GLASS], the unlit art glass and night windows) are
 * built specially by the library.
 *
 * Satin rather than wet finishes everywhere: a hand-rubbed case, aged brass and dull iron, so the
 * lamp light rolls off the surfaces instead of glazing them.
 */
object SaloonLooks {
    fun of(material: SaloonMaterial): Look? =
        when (material) {
            // Old mahogany: a scan of a worn cabinet, the shellac rubbed through at the edges.
            SaloonMaterial.MAHOGANY -> Look(SurfaceSource.WORN_CABINET, Rgb(0.82f, 0.62f, 0.56f))
            SaloonMaterial.WALNUT -> Look(SurfaceSource.PANELS, Rgb(0.62f, 0.55f, 0.50f))
            SaloonMaterial.EBONY_TRIM -> Look(SurfaceSource.ROSEWOOD, Rgb(0.16f, 0.13f, 0.12f), roughness = 0.5f)
            // Metals carry tarnish, grime and polishing scratches; bright only where handled.
            SaloonMaterial.BRASS -> Look(SurfaceSource.METAL_WEAR, Rgb(0.88f, 0.68f, 0.38f), metallic = 0.94f, normalScale = 0.85f)
            SaloonMaterial.COPPER -> Look(SurfaceSource.METAL_WEAR, Rgb(0.72f, 0.42f, 0.30f), metallic = 1f)
            SaloonMaterial.PETROL_ENAMEL -> Look(SurfaceSource.METAL_WEAR, Rgb(0.034f, 0.122f, 0.144f), roughness = 0.44f, metallic = 0.31f, normalScale = 0.26f)
            SaloonMaterial.BLUED_STEEL -> Look(SurfaceSource.METAL_WEAR, Rgb(0.095f, 0.245f, 0.43f), metallic = 0.79f, normalScale = 0.68f)
            SaloonMaterial.STEEL -> Look(SurfaceSource.METAL_WEAR, Rgb(0.55f, 0.59f, 0.64f), metallic = 0.83f, normalScale = 0.75f)
            SaloonMaterial.IRON -> Look(SurfaceSource.METAL_WEAR, Rgb(0.135f, 0.14f, 0.15f), metallic = 0.54f)
            // Cast-iron plate finished in gold paint: metallic flecks under a soft sheen.
            SaloonMaterial.CAST_GOLD -> Look(SurfaceSource.METAL_WEAR, Rgb(0.62f, 0.47f, 0.22f), metallic = 0.85f)
            // Smoked oak wainscot (concept #503626).
            // Satin, with its panel bevels' relief softened: glossy, they aliased into bright
            // dashed lines across the hall.
            SaloonMaterial.WAINSCOT -> Look(SurfaceSource.WAINSCOT, Rgb(0.95f, 0.8f, 0.66f), roughness = 0.74f, normalScale = 0.55f)
            // Russet paper with ochre palmettes, darkened and faded by years of lamp smoke
            // (concept #482925); the bake adds soot toward the ceiling and above every flame.
            SaloonMaterial.WALLPAPER -> Look(SurfaceSource.WALLPAPER, Rgb(0.62f, 0.62f, 0.72f), roughness = 0.88f)
            // Pressed tin whose cream paint has gone brown with smoke (concept #544536).
            // Its relief kept soft, so the tile rims do not glint into a wire grid at a distance.
            SaloonMaterial.TIN_CEILING -> Look(SurfaceSource.TIN, Rgb(0.48f, 0.42f, 0.40f), roughness = 0.62f, metallic = 0.15f, normalScale = 0.5f)
            SaloonMaterial.PAPER -> Look(SurfaceSource.ROLL_PAPER, Rgb(0.78f, 0.76f, 0.69f), roughness = 0.91f)
            SaloonMaterial.BELT_LEATHER -> Look(SurfaceSource.LEATHER, Rgb(0.8f, 0.6f, 0.45f))
            SaloonMaterial.WHISKEY -> Look(null, Rgb(0.42f, 0.17f, 0.03f), roughness = 0.12f)
            // Calfskin drum heads (one painted hide across each head, its roughness from the
            // hide) and rosewood xylophone bars.
            SaloonMaterial.PARCHMENT -> Look(SurfaceSource.CALFSKIN, Rgb(0.95f, 0.9f, 0.84f))
            SaloonMaterial.ROSEWOOD_BAR -> Look(SurfaceSource.ROSEWOOD, Rgb(0.78f, 0.45f, 0.38f), roughness = 0.36f)
            SaloonMaterial.SPRUCE -> Look(SurfaceSource.ACTION_WOOD, Rgb(0.48f, 0.43f, 0.35f), roughness = 0.68f)
            SaloonMaterial.MAPLE -> Look(SurfaceSource.ACTION_WOOD, Rgb(0.75f, 0.76f, 0.73f), roughness = 0.62f)
            // Stained, shellacked hardwood of the stack, bellows and motor.
            SaloonMaterial.DARK_WOOD -> Look(SurfaceSource.ROSEWOOD, Rgb(0.5f, 0.38f, 0.32f), roughness = 0.55f)
            SaloonMaterial.FELT -> Look(SurfaceSource.FELT, Rgb(0.40f, 0.06f, 0.06f), roughness = 0.95f)
            SaloonMaterial.FELT_GREEN -> Look(SurfaceSource.FELT, Rgb(0.09f, 0.2f, 0.12f), roughness = 0.95f)
            SaloonMaterial.FELT_WHITE -> Look(SurfaceSource.FELT, Rgb(0.78f, 0.72f, 0.6f), roughness = 0.95f)
            // Rubberised bellows cloth: near-black with a dull sheen.
            SaloonMaterial.LEATHER -> Look(SurfaceSource.LEATHER, Rgb(0.24f, 0.32f, 0.42f), normalScale = 0.6f)
            // Vulcanised rubber hose: near-black with a soft sheen along its curves.
            SaloonMaterial.RUBBER -> Look(null, Rgb(0.065f, 0.058f, 0.052f), roughness = 0.4f)
            // The piano case and the drum machine's woodwork: dark old mahogany veneer, its
            // grain running the length of each board (turned parts have their own copy of it).
            SaloonMaterial.VENEER -> Look(SurfaceSource.VENEER, Rgb(0.74f, 0.82f, 0.85f))
            SaloonMaterial.VENEER_TURNED -> Look(SurfaceSource.VENEER_TURNED, Rgb(0.74f, 0.82f, 0.85f))
            SaloonMaterial.IVORY -> Look(SurfaceSource.IVORY, Rgb(1f, 0.97f, 0.92f), roughness = 0.45f)
            // Waxed floorboards (concept #865939), worn paler at the edges by the scan itself.
            // The scan's roughness map is a flat 0.46: semi-gloss boards mirrored every lamp and
            // the bright patches of the environment in long streaks. Old wax is satin.
            SaloonMaterial.FLOOR -> Look(SurfaceSource.FLOOR, Rgb(0.98f, 0.8f, 0.62f), roughness = 0.64f, normalScale = 0.8f)
            // Gallery soffit and stair underside: old boards gone dark with smoke (the bake adds
            // stains and soot over the lamps).
            SaloonMaterial.CEILING -> Look(SurfaceSource.ROOF, Rgb(0.31f, 0.26f, 0.22f))
            // Antique silvering, dim and hazy with age: the bar lamps in front of it show as a
            // warm smear in the glass, not as glowing balls standing off behind them.
            SaloonMaterial.MIRROR -> Look(null, Rgb(0.3f, 0.29f, 0.27f), roughness = 0.3f, metallic = 1f)
            SaloonMaterial.CARD -> Look(null, Rgb(0.90f, 0.88f, 0.83f), roughness = 0.6f)
            SaloonMaterial.CHIP_RED -> Look(null, Rgb(0.55f, 0.06f, 0.05f), roughness = 0.45f)
            SaloonMaterial.NIGHT_WINDOW,
            SaloonMaterial.STAINED_AMBER,
            SaloonMaterial.STAINED_GREEN,
            SaloonMaterial.GLASS,
            -> null
        }
}
