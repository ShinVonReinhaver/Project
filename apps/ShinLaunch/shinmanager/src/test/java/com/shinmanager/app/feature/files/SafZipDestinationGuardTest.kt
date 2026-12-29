package com.shinmanager.app.feature.files

import android.net.Uri
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SafZipDestinationGuardTest {
    private val source = Uri.parse("content://provider/tree/root/document/folder")
    private val child = Uri.parse("content://provider/tree/root/document/folder%2Fchild")
    private val outside = Uri.parse("content://provider/tree/root/document/other")

    @Test
    fun rejectsDestinationEqualToArchivedDirectory() {
        assertFalse(isSafeZipDestination(source, source, true, true))
    }

    @Test
    fun rejectsDestinationNestedInsideArchivedDirectory() {
        assertFalse(isSafeZipDestination(source, child, true, true))
    }

    @Test
    fun allowsDestinationOutsideArchivedDirectory() {
        assertTrue(isSafeZipDestination(source, outside, true, false))
    }

    @Test
    fun doesNotApplyDirectoryContainmentRuleToSingleFile() {
        assertTrue(isSafeZipDestination(source, source, false, false))
    }
}
