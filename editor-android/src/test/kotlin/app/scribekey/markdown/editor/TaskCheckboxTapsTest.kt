package app.scribekey.markdown.editor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskCheckboxTapsTest {

    @Test
    fun `collapsed link taps are intercepted only in read-only mode`() {
        assertTrue(shouldInterceptCollapsedLinkTap(editable = false, editing = false))
        assertFalse(shouldInterceptCollapsedLinkTap(editable = true, editing = false))
        assertFalse(shouldInterceptCollapsedLinkTap(editable = true, editing = true))
        assertFalse(shouldInterceptCollapsedLinkTap(editable = false, editing = true))
    }
}
