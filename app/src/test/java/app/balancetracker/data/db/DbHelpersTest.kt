package app.balancetracker.data.db

import org.junit.Assert.assertEquals
import org.junit.Test

class DbHelpersTest {
    private fun cat(id: Long, archived: Boolean = false) =
        Category(id, "c$id", TxType.EXPENSE, color = 0, sortOrder = id.toInt(), archived = archived)

    private val all = listOf(cat(1), cat(2, archived = true), cat(3), cat(4, archived = true))

    @Test
    fun picker_hides_archived_categories() {
        assertEquals(listOf(1L, 3L), all.selectable(keepId = null).map { it.id })
    }

    @Test
    fun picker_keeps_the_archived_category_the_entry_already_has() {
        assertEquals(listOf(1L, 2L, 3L), all.selectable(keepId = 2).map { it.id })
        // an id that no longer exists changes nothing
        assertEquals(listOf(1L, 3L), all.selectable(keepId = 99).map { it.id })
    }

    @Test
    fun like_wildcards_become_plain_text() {
        assertEquals("phở bò", escapeLike("phở bò"))
        assertEquals("""50\%""", escapeLike("50%"))
        assertEquals("""a\_b""", escapeLike("a_b"))
        assertEquals("""C:\\dir""", escapeLike("""C:\dir"""))
        assertEquals("""\\\%\_""", escapeLike("""\%_"""))
    }
}
