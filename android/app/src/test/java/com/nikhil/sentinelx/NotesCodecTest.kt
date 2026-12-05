package com.nikhil.sentinelx

import com.google.gson.Gson
import com.nikhil.sentinelx.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The checklist codec and the v8 note fields.
 *
 * The codec's contract mirrors decodeDenominations: **decode never throws** — a
 * corrupt value degrades to an empty list while `content`, the plain-text mirror,
 * keeps the note readable. And because notes cross the `.sxv` boundary, the Gson
 * behaviour for archives written *before* these fields existed is pinned here too.
 */
class NotesCodecTest {

    @Test
    fun `encode and decode round-trip, including the characters JSON cares about`() {
        val items = listOf(
            CheckItem("Milk", done = false),
            CheckItem("Say \"hello\" \\ wave", done = true),
            CheckItem("रोटी and emoji 🗡", done = false),
            CheckItem("line\nbreak", done = true)
        )
        assertEquals(items, decodeCheckItems(items.encodeCheckItems()))
    }

    @Test
    fun `decode never throws, whatever it is fed`() {
        assertEquals(emptyList<CheckItem>(), decodeCheckItems(null))
        assertEquals(emptyList<CheckItem>(), decodeCheckItems(""))
        assertEquals(emptyList<CheckItem>(), decodeCheckItems("   "))
        assertEquals(emptyList<CheckItem>(), decodeCheckItems("not json at all"))
        assertEquals(emptyList<CheckItem>(), decodeCheckItems("{\"an\":\"object\"}"))
        assertEquals(emptyList<CheckItem>(), decodeCheckItems("[1, 2, 3]"))
        // A half-valid array keeps the valid entries rather than discarding everything.
        assertEquals(
            listOf(CheckItem("ok", true)),
            decodeCheckItems("[{\"text\":\"ok\",\"done\":true}, 42]")
        )
    }

    @Test
    fun `an empty checklist encodes to null, not an empty array`() {
        assertNull(emptyList<CheckItem>().encodeCheckItems())
    }

    @Test
    fun `the same list always encodes to the same string`() {
        val items = listOf(CheckItem("a", true), CheckItem("b", false))
        assertEquals(items.encodeCheckItems(), items.encodeCheckItems())
    }

    @Test
    fun `text to checklist conversion round-trips, done state included`() {
        val items = listOf(CheckItem("Buy nails", false), CheckItem("Paint door", true))
        assertEquals(items, textToItems(itemsToText(items)))
        // Blank lines vanish rather than becoming empty steps.
        assertEquals(listOf(CheckItem("only", false)), textToItems("\n  \nonly\n\n"))
    }

    @Test
    fun `a pre-v8 archive note deserialises with safe defaults`() {
        // Exactly what a v6/v7 archive holds for a note: none of the v8 keys.
        val old = """{"id":3,"title":"Ideas","content":"body","sigil":"WISDOM","timestamp":123}"""
        val note = Gson().fromJson(old, ProphecyEntity::class.java)

        assertEquals(Notes.TYPE_TEXT, note.noteType())
        assertFalse(note.isChecklist())
        assertFalse(note.isPinned)
        assertFalse(note.isArchived)
        assertFalse(note.isLocked)
        assertNull(note.colorHex)
        assertNull(note.folderName())
        assertEquals(emptyList<CheckItem>(), note.checklistItems())
    }

    @Test
    fun `folder names normalise so blank and null cannot become two folders`() {
        assertNull(ProphecyEntity(title = "t", content = "", folder = null).folderName())
        assertNull(ProphecyEntity(title = "t", content = "", folder = "   ").folderName())
        assertEquals("Work", ProphecyEntity(title = "t", content = "", folder = " Work ").folderName())
    }

    @Test
    fun `search looks inside checklist items and the folder, not just title and body`() {
        val note = ProphecyEntity(
            title = "Groceries", content = "",
            type = Notes.TYPE_CHECKLIST,
            checkItems = listOf(CheckItem("Cardamom"), CheckItem("Ghee")).encodeCheckItems(),
            folder = "Kitchen"
        )
        assertTrue(note.matchesQuery("cardamom"))
        assertTrue(note.matchesQuery("kitchen"))
        assertTrue(note.matchesQuery("grocer"))
        assertFalse(note.matchesQuery("saffron"))
        assertTrue(note.matchesQuery(""))
    }

    @Test
    fun `folder passcodes verify and reject, and never throw on hand-edited fields`() {
        val salt = newFolderSalt()
        val folder = FolderEntity(
            name = "Work", isLocked = true,
            passcodeSalt = salt, passcodeHash = hashFolderPasscode(salt, "open sesame")
        )
        assertTrue(folder.verifyPasscode("open sesame"))
        assertFalse(folder.verifyPasscode("open Sesame"))
        assertFalse(folder.verifyPasscode(""))
        // No passcode set, or garbage fields, is simply "does not verify".
        assertFalse(FolderEntity(name = "Loose").verifyPasscode("anything"))
        assertFalse(
            FolderEntity(name = "Broken", passcodeSalt = "xx", passcodeHash = "not hex")
                .verifyPasscode("anything")
        )
        // Two salts must not collide — that would make hashes portable across folders.
        assertTrue(newFolderSalt() != newFolderSalt())
    }

    @Test
    fun `a pre-v9 archive has no folder records and degrades to an empty list`() {
        val old = """{"prophecies":[{"id":1,"title":"Ideas","content":"body","sigil":"GENERAL","timestamp":1}],"version":8}"""
        val backup = Gson().fromJson(old, MasterBackup::class.java)
        assertTrue(backup.noteFolders.isEmpty())
        assertEquals("Ideas", backup.prophecies.single().title)
    }

    @Test
    fun `checklist progress is a fraction and empty lists do not divide by zero`() {
        val half = ProphecyEntity(
            title = "t", content = "",
            checkItems = listOf(CheckItem("a", true), CheckItem("b", false)).encodeCheckItems()
        )
        assertEquals(0.5f, half.checklistProgress())
        assertEquals(0f, ProphecyEntity(title = "t", content = "").checklistProgress())
    }
}
