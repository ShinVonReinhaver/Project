package com.shinmanager.app.feature.files.domain

import com.android.apksig.ApkVerifier
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

data class ApkMetadata(
    val packageName: String,
    val splitName: String?,
    val versionName: String?,
    val versionCode: String?,
    val minSdk: String?,
    val targetSdk: String?,
    val appLabel: String?,
    val permissions: List<String>,
    val components: List<String>,
    val dexFiles: List<String>,
    val zipEntryCount: Int,
    val resourceTableBytes: Long,
    val signatureVerified: Boolean,
    val signerCertificateSha256: String?,
    val v1Signature: Boolean,
    val v2Signature: Boolean,
    val v3Signature: Boolean,
)

object ApkMetadataInspector {
    private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
    private const val MAX_ENTRIES = 100_000
    private const val MAX_LIST_ITEMS = 256

    fun inspect(file: File): ApkMetadata? {
        if (!file.isFile || !file.extension.equals("apk", ignoreCase = true)) return null
        return try {
            ZipFile(file).use { zip ->
                val manifestEntry = zip.getEntry("AndroidManifest.xml") ?: return null
                val bytes = zip.getInputStream(manifestEntry).use(::readManifest)
                val doc = AxmlDocument.parse(bytes)
                val nodes = doc.nodes.filterIsInstance<AxmlNode.Start>()
                val manifest = nodes.firstOrNull { doc.elementName(it.element) == "manifest" }?.element
                    ?: return null
                val packageName = doc.findAttribute(manifest, "package", android = false)
                    ?.let(doc::stringValue)?.takeIf(PackageNames::isValid) ?: return null
                val application = nodes.firstOrNull { doc.elementName(it.element) == "application" }?.element
                val sdk = nodes.firstOrNull { doc.elementName(it.element) == "uses-sdk" }?.element
                fun value(element: AxmlElement?, name: String): String? =
                    element?.let { doc.findAttribute(it, name)?.let(doc::stringValue) }
                        ?: element?.let { doc.findAttribute(it, name)?.data?.takeIf { data -> data != -1 }?.toString() }
                val permissions = nodes.asSequence()
                    .filter { doc.elementName(it.element)?.startsWith("uses-permission") == true }
                    .mapNotNull { doc.findAttribute(it.element, "name")?.let(doc::stringValue) }
                    .distinct()
                    .take(MAX_LIST_ITEMS)
                    .toList()
                val components = nodes.asSequence()
                    .filter { doc.elementName(it.element) in setOf("activity", "activity-alias", "service", "receiver", "provider") }
                    .mapNotNull { doc.findAttribute(it.element, "name")?.let(doc::stringValue) }
                    .distinct()
                    .take(MAX_LIST_ITEMS)
                    .toList()
                val dexFiles = zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.matches(Regex("classes(\\d*)\\.dex")) }
                    .map { it.name }
                    .take(256)
                    .toList()
                var entries = 0
                var resourcesBytes = 0L
                val enumeration = zip.entries()
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    entries++
                    if (entries > MAX_ENTRIES) return null
                    if (entry.name == "resources.arsc" && entry.size > 0) resourcesBytes = entry.size
                }
                val verification = runCatching { ApkVerifier.Builder(file).build().verify() }.getOrNull()
                val certificate = verification?.signerCertificates?.firstOrNull()?.encoded
                val certificateSha256 = certificate?.let { encoded ->
                    MessageDigest.getInstance("SHA-256").digest(encoded).joinToString("") {
                        "%02x".format(it.toInt() and 0xff)
                    }
                }
                ApkMetadata(
                    packageName = packageName,
                    splitName = doc.findAttribute(manifest, "split", android = false)?.let(doc::stringValue),
                    versionName = value(manifest, "versionName"),
                    versionCode = value(manifest, "versionCode"),
                    minSdk = value(sdk, "minSdkVersion"),
                    targetSdk = value(sdk, "targetSdkVersion"),
                    appLabel = application?.let { doc.findAttribute(it, "label")?.let(doc::stringValue) },
                    permissions = permissions,
                    components = components,
                    dexFiles = dexFiles,
                    zipEntryCount = entries,
                    resourceTableBytes = resourcesBytes,
                    signatureVerified = verification?.isVerified == true,
                    signerCertificateSha256 = certificateSha256,
                    v1Signature = verification?.isVerifiedUsingV1Scheme == true,
                    v2Signature = verification?.isVerifiedUsingV2Scheme == true,
                    v3Signature = verification?.isVerifiedUsingV3Scheme == true,
                )
            }
        } catch (_: IOException) {
            null
        } catch (_: AxmlException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private class ManifestLimitException : IOException()

    private fun readManifest(input: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_MANIFEST_BYTES) throw ManifestLimitException()
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
