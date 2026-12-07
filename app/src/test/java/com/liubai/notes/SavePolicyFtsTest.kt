package com.liubai.notes

import com.liubai.notes.data.FtsQuery
import com.liubai.notes.ui.editor.SavePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavePolicyFtsTest {
    @Test
    fun save_policy_blocks_unloaded_deleted_and_blank_new() {
        assertFalse(SavePolicy.shouldSave(false, false, true, false, false, false))
        assertFalse(SavePolicy.shouldSave(true, true, true, false, false, false))
        assertFalse(SavePolicy.shouldSave(true, false, false, false, false, false))
        assertFalse(SavePolicy.shouldSave(true, false, true, true, true, true))
        assertTrue(SavePolicy.shouldSave(true, false, true, true, false, true))
        assertTrue(SavePolicy.shouldSave(true, false, true, false, true, true))
    }

    @Test
    fun fts_query_empty_is_null_and_chinese_uses_near() {
        assertNull(FtsQuery.build("  "))
        val query = FtsQuery.build("笔记")
        assertTrue(query!!.contains("NEAR"))
        assertTrue(query.contains("笔"))
        assertTrue(query.contains("记"))
    }

    @Test
    fun fts_query_escapes_quotes() {
        val query = FtsQuery.build("a\"b")
        assertTrue(query!!.contains("\"\""))
    }
}
