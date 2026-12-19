package com.cheshire.wallpaperswitcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StoragePathTest {
    @Test
    fun `a folder on the device's storage shows as its path`() {
        assertEquals("Pictures/Panoramas", storagePath("primary:Pictures/Panoramas"))
    }

    @Test
    fun `the storage's top folder has a name`() {
        assertEquals("Internal storage", storagePath("primary:"))
    }

    @Test
    fun `another volume keeps its ID in front`() {
        assertEquals("1234-5678/DCIM", storagePath("1234-5678:DCIM"))
        assertEquals("1234-5678", storagePath("1234-5678:"))
    }
}
