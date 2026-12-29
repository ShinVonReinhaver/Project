package com.shinmanager.app.feature.files.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestClonerTest {

    private val original: ByteArray = javaClass.getResourceAsStream("/shinmanager-manifest.bin")!!.readBytes()

    private fun doc() = AxmlDocument.parse(original)

    private fun starts(d: AxmlDocument, name: String) =
        d.nodes.filterIsInstance<AxmlNode.Start>().map { it.element }.filter { d.elementName(it) == name }

    private fun attr(d: AxmlDocument, e: AxmlElement, name: String, android: Boolean = true) =
        d.findAttribute(e, name, android)?.let { d.stringValue(it) }

    @Test
    fun roundTripOfRealAapt2ManifestIsByteIdentical() {
        assertTrue(original.contentEquals(doc().toBytes()))
    }

    @Test
    fun packageAuthoritiesAndOwnPermissionsAreRenamedButClassNamesAreNot() {
        val d = doc()

        val result = ManifestCloner.transform(d, "com.klon.shin", null)
        val reparsed = AxmlDocument.parse(d.toBytes())

        assertEquals("com.shinmanager.app", result.oldPackage)
        assertEquals("com.klon.shin", ManifestCloner.readPackage(reparsed))
        val perms = starts(reparsed, "permission").map { attr(reparsed, it, "name") } +
            starts(reparsed, "uses-permission").map { attr(reparsed, it, "name") }
        assertTrue(perms.contains("com.klon.shin.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"))
        assertFalse(perms.any { it?.startsWith("com.shinmanager.app") == true })
        assertTrue(perms.contains("android.permission.QUERY_ALL_PACKAGES"))
        val authorities = starts(reparsed, "provider").map { attr(reparsed, it, "authorities") }
        assertTrue(authorities.contains("com.klon.shin.fileprovider"))
        assertTrue(authorities.all { it?.startsWith("com.klon.shin") == true })
        assertEquals("com.shinmanager.app.ShinManagerApp", attr(reparsed, starts(reparsed, "application").single(), "name"))
        assertTrue(starts(reparsed, "activity").map { attr(reparsed, it, "name") }.contains("com.shinmanager.app.MainActivity"))
    }

    @Test
    fun relativeAndShortClassNamesBecomeFullyQualifiedWithTheOldPackage() {
        val d = doc()
        val app = starts(d, "application").single()
        d.setString(d.findAttribute(app, "name")!!, ".MyApp")
        val activity = starts(d, "activity").first()
        d.setString(d.findAttribute(activity, "name")!!, "Pendek")

        ManifestCloner.transform(d, "com.klon.shin", null)
        val r = AxmlDocument.parse(d.toBytes())

        assertEquals("com.shinmanager.app.MyApp", attr(r, starts(r, "application").single(), "name"))
        assertEquals("com.shinmanager.app.Pendek", attr(r, starts(r, "activity").first(), "name"))
    }

    @Test
    fun labelIsSetOnApplicationOnlyWhenRequested() {
        val untouched = doc()
        ManifestCloner.transform(untouched, "com.klon.shin", null)
        val app0 = starts(untouched, "application").single()
        assertNull(untouched.stringValue(untouched.findAttribute(app0, "label")!!)) // masih referensi resource

        val labeled = doc()
        ManifestCloner.transform(labeled, "com.klon.shin", "Klon Shin")
        val r = AxmlDocument.parse(labeled.toBytes())
        assertEquals("Klon Shin", attr(r, starts(r, "application").single(), "label"))
    }

    @Test
    fun sharedUserIdIsRemoved() {
        val d = doc()
        val root = starts(d, "manifest").single()
        root.attributes += AxmlAttribute(
            namespace = d.strings.indexOf(AxmlDocument.ANDROID_NS),
            name = d.addString("sharedUserId"),
            rawValue = d.addString("com.contoh.uid"),
            dataType = AxmlDocument.TYPE_STRING,
            data = d.addString("com.contoh.uid"),
        )
        assertEquals("com.contoh.uid", attr(d, root, "sharedUserId"))

        ManifestCloner.transform(d, "com.klon.shin", null)

        assertNull(attr(AxmlDocument.parse(d.toBytes()), starts(AxmlDocument.parse(d.toBytes()), "manifest").single(), "sharedUserId"))
    }

    @Test
    fun helperRulesBehave() {
        assertEquals("new.perm.X", ManifestCloner.renamePrefix("old.perm.X", "old", "new"))
        assertEquals("new", ManifestCloner.renamePrefix("old", "old", "new"))
        assertEquals("older.X", ManifestCloner.renamePrefix("older.X", "old", "new"))
        assertEquals("android.permission.CAMERA", ManifestCloner.renamePrefix("android.permission.CAMERA", "old", "new"))
        assertEquals("new:remote", ManifestCloner.renamePrefix("old:remote", "old", "new"))
        assertEquals("new.a;new.b.c", ManifestCloner.rewriteAuthorities("old.a;b.c", "old", "new"))
        assertEquals(
            "com.klon.shin.vendor.com.shinmanager.app.provider",
            ManifestCloner.rewriteAuthorities("vendor.com.shinmanager.app.provider", "com.shinmanager.app", "com.klon.shin"),
        )
        assertEquals(
            "com.klon.shin.provider",
            ManifestCloner.rewriteAuthorities("com.shinmanager.app.provider", "com.shinmanager.app", "com.klon.shin"),
        )
        assertEquals(
            '$' + "{applicationId}.provider",
            ManifestCloner.rewriteAuthorities('$' + "{applicationId}.provider", "com.shinmanager.app", "com.klon.shin"),
        )
        assertTrue(PackageNames.isValid("com.contoh.app_1"))
        assertFalse(PackageNames.isValid("com"))
        assertFalse(PackageNames.isValid("com.1abc"))
        assertFalse(PackageNames.isValid("com..x"))
    }
}
