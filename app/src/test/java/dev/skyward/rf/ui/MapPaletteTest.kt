package dev.skyward.rf.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The coloured basemap: which source pixel becomes land, water, road or vegetation.
 *
 * The colours below are OpenStreetMap Carto's own fills, because the recolour has to work from
 * the tiles the app actually downloads - there is no vector data behind any of this, so the
 * separation is what the cartography happens to look like.
 */
class MapPaletteTest {

    /** The atlas constants carry a solid alpha; a pixel is compared on its colour alone. */
    private fun rgb(colour: Int) = colour and 0x00FFFFFF

    @Test
    fun `water is the only blue fill, and it becomes blue`() {
        assertEquals(rgb(Atlas.WATER), rgb(atlasPixel(0xFFAAD3DF.toInt())))
        // A deeper sea tone reads as water too.
        assertEquals(rgb(Atlas.WATER), rgb(atlasPixel(0xFF8FC9DA.toInt())))
    }

    @Test
    fun `the land base becomes green rather than grey`() {
        assertEquals(rgb(Atlas.LAND), rgb(atlasPixel(0xFFF2EFE9.toInt())))
    }

    @Test
    fun `residential streets are the near-white fill and become road grey`() {
        assertEquals(rgb(Atlas.ROAD), rgb(atlasPixel(0xFFFFFFFF.toInt())))
    }

    @Test
    fun `the warm pastels of the major roads are road too`() {
        // Primary (amber), motorway (pink), secondary (yellow).
        assertEquals(rgb(Atlas.ROAD), rgb(atlasPixel(0xFFFCD6A4.toInt())))
        assertEquals(rgb(Atlas.ROAD), rgb(atlasPixel(0xFFE892A2.toInt())))
        assertEquals(rgb(Atlas.ROAD), rgb(atlasPixel(0xFFF7FABF.toInt())))
    }

    @Test
    fun `buildings are their own tone, not road`() {
        assertEquals(rgb(Atlas.BUILT), rgb(atlasPixel(0xFFD9D0C9.toInt())))
    }

    @Test
    fun `carto ink is toned into the land instead of drawn as grey`() {
        // A railway's dashes and a road's casing are neutral darks. They used to be painted as
        // near-black greys, which read as stray grey lines on the green; the atlas has one grey
        // and it is the roads. Label text is the exception, and it is the one below.
        assertEquals(rgb(Atlas.FAINT), rgb(atlasPixel(0xFF707070.toInt())))
        assertEquals(rgb(Atlas.BUILT), rgb(atlasPixel(0xFFB5B5B5.toInt())))
        assertEquals(0x56, (Atlas.ROAD shr 16) and 0xFF)
    }

    @Test
    fun `vegetation is green, and a shade apart from bare land`() {
        assertEquals(rgb(Atlas.GREEN), rgb(atlasPixel(0xFFC8FACC.toInt())))
        assertEquals(rgb(Atlas.GREEN), rgb(atlasPixel(0xFFADD19E.toInt())))
        assertNotEquals(Atlas.LAND, Atlas.GREEN)
    }

    @Test
    fun `dark cartography is toned into the land, because colour cannot tell a word from a hatch`() {
        // Carto's neutral street names are #333 and some names are #666. Route shields and exit
        // numbers can be tinted instead and are handled by the shape test below. A railway's
        // hatching and a boundary are those same neutrals, so the atlas tones every dark neutral
        // into the land and the words are found by shape instead.
        assertEquals(rgb(Atlas.FAINT), rgb(atlasPixel(0xFF333333.toInt())))
        assertEquals(rgb(Atlas.FAINT), rgb(atlasPixel(0xFF666666.toInt())))
        assertEquals(rgb(Atlas.FAINT), rgb(atlasPixel(0xFF000000.toInt())))
        // The grey the words are set in has to be well clear of the land and the road under them.
        val label = (Atlas.LABEL shr 16) and 0xFF
        assertTrue("the words are light", label > 180)
        assertTrue("and far from the road grey", label - ((Atlas.ROAD shr 16) and 0xFF) > 60)
    }

    @Test
    fun `a small dark mark is a word, a long dark line is cartography`() {
        val w = 44
        val px = IntArray(w) { 0xFFF2EFE9.toInt() } // bare land
        for (x in 4..6) px[x] = 0xFF333333.toInt() // a letter
        for (x in 8..10) px[x] = 0xFF333333.toInt() // and the letter beside it: a word
        px[3] = 0xFF8A8A8A.toInt() // its anti-aliased edge, half way to the land
        for (x in 16..43) px[x] = 0xFF333333.toInt() // hatching, longer than any letter

        val words = textMask(px, w, 1)

        assertTrue("the letters are a word", words[5])
        assertTrue("and their anti-aliased edge is taken with them", words[3])
        assertFalse("the hatch is cartography", words[30])
        // A lone mark is not a word: a hatch dash or a symbol stands by itself.
        val lone = IntArray(12) { if (it == 5) 0xFF333333.toInt() else 0xFFF2EFE9.toInt() }
        assertFalse("a mark on its own stays cartography", textMask(lone, 12, 1)[5])
        // Land is never painted as a word, even beside one.
        assertFalse(words[0])
    }

    @Test
    fun `tinted lettering on a road shield is re-inked in both palettes`() {
        val w = 40
        val h = 14
        val shield = 0xFFF5D6CE.toInt() // a US route shield: pale pink plate
        val px = IntArray(w * h) { shield }
        val ink = 0xFF5F3730.toInt() // warm brown lettering from the shield
        // Four letter strokes in a row, like "US 431", with gaps inside the word gap.
        for (x in listOf(6, 7, 10, 11, 15, 16, 19, 20)) {
            for (y in 3..9) px[y * w + x] = ink
        }

        val words = textMask(px, w, h)

        assertTrue("the shield's lettering is a word", words[5 * w + 6])
        assertTrue("the last digit is a word too", words[5 * w + 19])
        assertFalse("the shield plate stays a plate", words[0])
        val atlas = atlasPixels(px, w, h)
        assertEquals(rgb(Atlas.LABEL), rgb(atlas[5 * w + 6]))
        assertEquals(rgb(Atlas.ROAD), rgb(atlas[0]))
        val night = nightPixels(px, w, h)
        assertEquals(rgb(NightInk.LETTER), rgb(night[5 * w + 6]))
        assertTrue(
            "the sign stands clear of its dark plate",
            ((night[5 * w + 6] shr 16) and 0xFF) - ((night[0] shr 16) and 0xFF) > 60,
        )
    }

    @Test
    fun `a dark red exit number on a motorway is re-inked`() {
        val w = 36
        val h = 14
        val px = IntArray(w * h) { 0xFFE892A2.toInt() } // pink motorway fill
        val ink = 0xFFAA3030.toInt() // dark red digits
        for (x in listOf(6, 7, 12, 13)) {
            for (y in 3..9) px[y * w + x] = ink
        }

        val words = textMask(px, w, h)

        assertTrue("the first digit is a word", words[5 * w + 6])
        assertTrue("the second digit is a word", words[5 * w + 12])
        val atlas = atlasPixels(px, w, h)
        assertEquals(rgb(Atlas.LABEL), rgb(atlas[5 * w + 6]))
        assertEquals(rgb(Atlas.ROAD), rgb(atlas[0]))
    }

    @Test
    fun `small tinted specks along a road are not lettering`() {
        val w = 24
        val h = 10
        val px = IntArray(w * h) { 0xFFE892A2.toInt() } // pink motorway fill
        // Two warm anti-aliased scuffs, the kind an anti-aliased road edge leaves behind.
        val scuff = 0xFF91766D.toInt()
        for (y in 4..5) {
            for (x in listOf(3, 4, 7, 8)) px[y * w + x] = scuff
        }

        val words = textMask(px, w, h)

        assertFalse("a short scuff is not a word", words[4 * w + 3])
        assertFalse("nor is the one beside it", words[4 * w + 7])
    }

    @Test
    fun `the dark basemap keeps its scrim, but not over the words`() {
        val w = 12
        val px = IntArray(w) { 0xFFF2EFE9.toInt() } // bare land
        for (x in 2..3) px[x] = 0xFF666666.toInt() // a street name's first letter
        for (x in 6..7) px[x] = 0xFF666666.toInt() // and the next one

        val out = nightPixels(px, w, 1)

        val ground = (out[0] shr 16) and 0xFF
        assertTrue("the land is dimmed the way the scrim dimmed it", ground < 0x80)
        assertEquals(rgb(NightInk.LETTER), rgb(out[6]))
        assertTrue("the word stands well clear of the ground", ((out[6] shr 16) and 0xFF) - ground > 60)
        // The scrim is baked into a copy: the caller's tile is not edited under it.
        assertEquals(0xFFF2EFE9.toInt(), px[0])
    }

    @Test
    fun `a transparent pixel is left exactly as it was`() {
        assertEquals(0, atlasPixel(0))
    }

    @Test
    fun `alpha is carried through the recolour`() {
        val toned = atlasPixel(0x80AAD3DF.toInt())
        assertEquals(0x80, (toned ushr 24) and 0xFF)
        assertEquals(rgb(Atlas.WATER), rgb(toned))
    }
}
