package dev.odinportal.lumen.core.library

import android.net.Uri
import android.provider.DocumentsContract
import dev.odinportal.lumen.core.library.LibraryFolders.Folder
import dev.odinportal.lumen.core.library.LibraryFolders.Needs
import dev.odinportal.lumen.core.library.LibraryFolders.Target
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibraryFoldersTest {
    private val all = Needs(gameNative = true, droidDeck = true, roms = true)

    @Test
    fun anEmptyLibraryFolderGetsAFolderPerSource() {
        val plan = LibraryFolders.plan(emptyList(), all, romsElsewhere = false)
        assertEquals(Target.Create("gamenative"), plan.gameNative)
        assertEquals(Target.Create("droiddeck"), plan.droidDeck)
        assertEquals(Target.Create("roms"), plan.roms)
    }

    @Test
    fun foldersAlreadyThereAreUsedWhateverTheirCase() {
        // the user's own layout: GameNative already exports to Lumen/gamenative, ES-DE style ROMs in Lumen/ROMs
        val subfolders = listOf(Folder("primary:Lumen/gamenative", "gamenative"), Folder("primary:Lumen/ROMs", "ROMs"), Folder("x", "DroidDeck"))
        val plan = LibraryFolders.plan(subfolders, all, romsElsewhere = true)
        assertEquals(Target.Existing("primary:Lumen/gamenative"), plan.gameNative)
        assertEquals(Target.Existing("x"), plan.droidDeck)
        assertEquals(Target.Existing("primary:Lumen/ROMs"), plan.roms)
    }

    @Test
    fun sourcesThatHaveAFolderKeepIt() {
        val plan = LibraryFolders.plan(emptyList(), Needs(gameNative = false, droidDeck = true, roms = false), romsElsewhere = false)
        assertNull(plan.gameNative)
        assertEquals(Target.Create("droiddeck"), plan.droidDeck)
        assertNull(plan.roms)
    }

    @Test
    fun aRomsFolderChosenAsTheLibraryFolderIsTheRomsFolder() {
        val plan = LibraryFolders.plan(listOf(Folder("primary:ROMs/nes", "nes"), Folder("primary:ROMs/psx", "psx")), all, romsElsewhere = false)
        assertEquals(Target.Root, plan.roms)
    }

    @Test
    fun anEsDeRomsFolderElsewhereIsOfferedInsteadOfAnEmptyNewOne() {
        assertNull(LibraryFolders.plan(emptyList(), all, romsElsewhere = true).roms)
    }

    @Test
    fun aFolderInsideTheTreeSharesTheTreesGrant() {
        val tree = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FLumen")
        val inside = SafLocation.folderInside(tree, "primary:Documents/Lumen/gamenative")
        assertEquals(tree, SafLocation.grantUri(inside))
        assertEquals("primary:Documents/Lumen/gamenative", SafLocation.documentId(inside))
        assertEquals("primary:Documents/Lumen", SafLocation.documentId(tree))
        assertTrue(SafLocation.sameGrant(tree.toString(), inside.toString()))
        assertFalse(SafLocation.sameGrant(tree.toString(), "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FLumen2"))
        assertFalse(SafLocation.sameGrant(null, tree.toString()))
    }

    @Test
    fun aTreeStoredBeforeTheLibraryFolderStillReadsFromItsTop() {
        // a folder picked on its own (the only kind before the library folder existed) keeps working as it was
        val old = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ALumen%2Fgamenative")
        assertEquals(old, SafLocation.grantUri(old))
        assertEquals("primary:Lumen/gamenative", SafLocation.documentId(old))
    }

    @Test
    fun thePickerStartsOnTheFolderItself() {
        val inside = SafLocation.folderInside(
            Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ALumen"),
            "primary:Lumen/roms",
        )
        val start = SafLocation.pickerStart(inside)
        assertEquals("primary:Lumen/roms", DocumentsContract.getDocumentId(start))
        assertEquals(SafLocation.storageFolder("primary:Lumen/roms"), start)
    }

    private fun grant(documentId: String) = LibraryFolders.Grant("tree:$documentId", documentId)

    @Test
    fun heldGrantsAreMatchedToTheFoldersWhoseSettingsWereLost() {
        // the user's Odin: GameNative's folder granted on its own, plus an ES-DE ROMs folder and an unrelated grant
        val grants = listOf(grant("primary:Pictures"), grant("primary:Lumen/gamenative"), grant("primary:ROMs"))
        val adoption = LibraryFolders.adopt(grants, library = true, needs = all)
        assertEquals("tree:primary:Lumen/gamenative", adoption.gameNative)
        assertNull(adoption.droidDeck)
        assertEquals("tree:primary:ROMs", adoption.roms)
        assertNull(adoption.library)
    }

    @Test
    fun aHeldLibraryFolderComesBackInAnyCaseAndOnEitherPath() {
        assertEquals("tree:primary:Lumen", LibraryFolders.adopt(listOf(grant("primary:Lumen")), library = true, needs = all).library)
        assertEquals(
            "tree:primary:Documents/Lumen",
            LibraryFolders.adopt(listOf(grant("primary:Documents/Lumen")), library = true, needs = all).library,
        )
        val upper = LibraryFolders.adopt(listOf(grant("primary:Documents/LUMEN/DroidDeck/")), library = true, needs = all)
        assertEquals("tree:primary:Documents/LUMEN/DroidDeck/", upper.droidDeck)
        assertNull("a folder named like a source outside Lumen isn't taken", LibraryFolders.adopt(listOf(grant("primary:gamenative")), library = true, needs = all).gameNative)
    }

    @Test
    fun foldersStillSetAreNeverReplaced() {
        val grants = listOf(grant("primary:Lumen"), grant("primary:Lumen/gamenative"), grant("1234-ABCD:Lumen/roms"))
        val adoption = LibraryFolders.adopt(grants, library = false, needs = Needs(gameNative = false, droidDeck = true, roms = true))
        assertNull(adoption.library)
        assertNull(adoption.gameNative)
        assertEquals("tree:1234-ABCD:Lumen/roms", adoption.roms)
        assertFalse(LibraryFolders.adopt(emptyList(), library = true, needs = all).any)
    }
}
