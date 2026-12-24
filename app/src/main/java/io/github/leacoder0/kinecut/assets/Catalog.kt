package io.github.leacoder0.kinecut.assets

/** Kinds of content the store sells (for free) and the editor consumes. */
enum class AssetType(val label: String) {
    STICKER("Stickers"),
    EFFECT("Effects"),
    FILTER("Filters"),
    FONT("Fonts"),
    MUSIC("Music"),
    SFX("Sound Effects"),
}

data class AssetItem(val id: String, val name: String)

data class AssetPack(
    val id: String,
    val type: AssetType,
    val name: String,
    val description: String,
    val items: List<AssetItem>,
    /** Two ARGB colours for the generated cover gradient. */
    val cover: Pair<Int, Int>,
    val installedByDefault: Boolean = false,
    val featured: Boolean = false,
)

/** GPU effect kinds; the ordinal is the shader mode, so only append. */
enum class FilterKind(val id: String, val label: String, val timeBased: Boolean = false) {
    MONO("mono", "Mono"),
    SEPIA("sepia", "Sepia"),
    WARM("warm", "Warm"),
    COOL("cool", "Cool"),
    VINTAGE("vintage", "Vintage"),
    VIVID("vivid", "Vivid"),
    FADE("fade", "Fade"),
    NOIR("noir", "Noir"),
    CYBER("cyber", "Cyber"),
    INVERT("invert", "Invert"),
    BLUR("blur", "Blur"),
    VIGNETTE("vignette", "Vignette"),
    PIXELATE("pixelate", "Pixelate"),
    GLITCH("glitch", "Glitch", timeBased = true),
    GRAIN("grain", "Film Grain", timeBased = true),
    SCANLINES("scanlines", "Scanlines"),
    MIRROR("mirror", "Mirror"),
    ;

    companion object {
        fun of(id: String?): FilterKind? = entries.firstOrNull { it.id == id }
    }
}

/** Font ids are Android system font family names, so no font files ship with the app. */
object Fonts {
    val all = listOf(
        "sans-serif" to "Sans", "serif" to "Serif", "monospace" to "Mono",
        "casual" to "Casual", "cursive" to "Cursive",
        "sans-serif-condensed" to "Condensed", "sans-serif-black" to "Black", "sans-serif-thin" to "Thin",
        "sans-serif-light" to "Light", "sans-serif-medium" to "Medium", "sans-serif-smallcaps" to "Small Caps",
        "serif-monospace" to "Typewriter",
    )

    fun name(id: String) = all.firstOrNull { it.first == id }?.second ?: id
}

object Catalog {
    private fun emoji(vararg e: String) = e.map { AssetItem("emoji:$it", it) }
    private fun shapes(vararg ids: Pair<String, String>) = ids.map { (id, n) -> AssetItem("shape:$id", n) }
    private fun filters(vararg k: FilterKind) = k.map { AssetItem(it.id, it.label) }
    private fun fonts(vararg ids: String) = ids.map { AssetItem(it, Fonts.name(it)) }
    private fun sounds(list: List<SynthSound>, category: String? = null) =
        list.filter { category == null || it.category == category }.map { AssetItem(it.id, it.name) }

    val packs: List<AssetPack> by lazy {
        listOf(
            AssetPack("stk_faces", AssetType.STICKER, "Faces", "Expressive emoji faces.", emoji("😀", "😂", "😍", "😎", "🤩", "😭", "😡", "🤯", "😴", "🥳", "😱", "🤔"), 0xFFFFB300.toInt() to 0xFFFF6F00.toInt(), installedByDefault = true),
            AssetPack("stk_love", AssetType.STICKER, "Love", "Hearts and sparkles.", emoji("❤️", "💖", "💕", "💘", "😘", "🌹", "💍", "✨", "💌", "🫶"), 0xFFFF4081.toInt() to 0xFFC2185B.toInt(), featured = true),
            AssetPack("stk_party", AssetType.STICKER, "Party", "Celebrate everything.", emoji("🎉", "🎊", "🎂", "🎁", "🎈", "🥂", "🍾", "🪩", "🎆", "🏆"), 0xFF7C4DFF.toInt() to 0xFF304FFE.toInt(), featured = true),
            AssetPack("stk_animals", AssetType.STICKER, "Animals", "Cute critters.", emoji("🐶", "🐱", "🐼", "🦊", "🐵", "🦁", "🐸", "🐧", "🦄", "🐙"), 0xFF66BB6A.toInt() to 0xFF1B5E20.toInt()),
            AssetPack("stk_food", AssetType.STICKER, "Food", "Tasty bites.", emoji("🍕", "🍔", "🍟", "🌮", "🍣", "🍩", "🍦", "☕", "🍓", "🥑"), 0xFFFF7043.toInt() to 0xFFBF360C.toInt()),
            AssetPack("stk_travel", AssetType.STICKER, "Travel", "Wanderlust.", emoji("✈️", "🌍", "🏖️", "🗺️", "🏔️", "🚗", "🚀", "📸", "🧳", "🗽"), 0xFF29B6F6.toInt() to 0xFF01579B.toInt(), featured = true),
            AssetPack("stk_weather", AssetType.STICKER, "Weather", "Sun, rain, and snow.", emoji("☀️", "🌈", "⛅", "🌧️", "⛈️", "❄️", "🌙", "⭐", "🔥", "💧"), 0xFF26C6DA.toInt() to 0xFF006064.toInt()),
            AssetPack(
                "stk_callouts", AssetType.STICKER, "Callouts", "Arrows, bubbles and pointers.",
                shapes("bubble" to "Speech", "thought" to "Thought", "arrow_right" to "Arrow", "arrow_curved" to "Curved Arrow", "circle_mark" to "Circle", "underline" to "Underline", "check" to "Check", "cross" to "Cross"),
                0xFFFFEE58.toInt() to 0xFFF9A825.toInt(), installedByDefault = true,
            ),
            AssetPack(
                "stk_badges", AssetType.STICKER, "Badges", "Labels for social videos.",
                shapes("badge_new" to "NEW", "badge_sale" to "SALE", "badge_live" to "LIVE", "subscribe" to "Subscribe", "like" to "Like", "starburst" to "Burst", "star" to "Star", "ribbon" to "Ribbon"),
                0xFFEF5350.toInt() to 0xFF8E24AA.toInt(), featured = true,
            ),
            AssetPack(
                "stk_frames", AssetType.STICKER, "Frames", "Full-frame borders.",
                shapes("frame_polaroid" to "Polaroid", "frame_film" to "Film", "frame_glow" to "Glow", "frame_corners" to "Corners"),
                0xFF8D6E63.toInt() to 0xFF3E2723.toInt(),
            ),
            AssetPack("fx_color", AssetType.FILTER, "Basic Filters", "Everyday colour looks.", filters(FilterKind.MONO, FilterKind.SEPIA, FilterKind.WARM, FilterKind.COOL, FilterKind.VIVID, FilterKind.FADE), 0xFF90A4AE.toInt() to 0xFF37474F.toInt(), installedByDefault = true),
            AssetPack("fx_cinema", AssetType.FILTER, "Cinema Looks", "Moody film grades.", filters(FilterKind.VINTAGE, FilterKind.NOIR, FilterKind.CYBER, FilterKind.INVERT), 0xFF00BFA5.toInt() to 0xFF6200EA.toInt(), featured = true),
            AssetPack("fx_lens", AssetType.EFFECT, "Lens Effects", "Blur, vignette, pixelate, mirror.", filters(FilterKind.BLUR, FilterKind.VIGNETTE, FilterKind.PIXELATE, FilterKind.MIRROR), 0xFF5C6BC0.toInt() to 0xFF1A237E.toInt(), installedByDefault = true),
            AssetPack("fx_retro", AssetType.EFFECT, "Retro FX", "Glitch, grain and scanlines.", filters(FilterKind.GLITCH, FilterKind.GRAIN, FilterKind.SCANLINES), 0xFFE040FB.toInt() to 0xFF00E5FF.toInt(), featured = true),
            AssetPack("font_basic", AssetType.FONT, "Basic Fonts", "Clean everyday type.", fonts("sans-serif", "serif", "monospace"), 0xFF78909C.toInt() to 0xFF263238.toInt(), installedByDefault = true),
            AssetPack("font_hand", AssetType.FONT, "Handwritten", "Casual and script styles.", fonts("casual", "cursive"), 0xFFFFCA28.toInt() to 0xFFE65100.toInt()),
            AssetPack("font_display", AssetType.FONT, "Display", "Headline weights and widths.", fonts("sans-serif-condensed", "sans-serif-black", "sans-serif-thin", "sans-serif-light", "sans-serif-medium", "sans-serif-smallcaps", "serif-monospace"), 0xFF212121.toInt() to 0xFF616161.toInt(), featured = true),
        ) + audioPacks()
    }

    private fun audioPacks(): List<AssetPack> {
        val palette = listOf(
            0xFF26A69A.toInt() to 0xFF004D40.toInt(), 0xFFAB47BC.toInt() to 0xFF4A148C.toInt(),
            0xFFFFA726.toInt() to 0xFFE65100.toInt(), 0xFF42A5F5.toInt() to 0xFF0D47A1.toInt(),
            0xFFEC407A.toInt() to 0xFF880E4F.toInt(), 0xFF9CCC65.toInt() to 0xFF33691E.toInt(),
        )
        val music = Synth.music.map { it.category }.distinct().mapIndexed { i, cat ->
            AssetPack("music_$cat".lowercase(), AssetType.MUSIC, "$cat Music", "Loopable $cat background tracks.".lowercase().replaceFirstChar(Char::uppercase), sounds(Synth.music, cat), palette[i % palette.size], installedByDefault = i < 2, featured = i == 2)
        }
        val sfx = Synth.sfx.map { it.category }.distinct().mapIndexed { i, cat ->
            AssetPack("sfx_$cat".lowercase(), AssetType.SFX, "$cat SFX", "$cat sound effects.", sounds(Synth.sfx, cat), palette[(i + 3) % palette.size], installedByDefault = i < 2)
        }
        return music + sfx
    }

    fun pack(id: String) = packs.firstOrNull { it.id == id }
    fun packsOf(type: AssetType) = packs.filter { it.type == type }
}
