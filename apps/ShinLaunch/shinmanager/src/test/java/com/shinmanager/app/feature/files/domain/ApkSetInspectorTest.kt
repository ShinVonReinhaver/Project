package com.shinmanager.app.feature.files.domain

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkSetInspectorTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val baseManifest = javaClass.getResourceAsStream("/shinmanager-manifest.bin")!!.readBytes()

    private fun manifest(
        packageName: String = "com.shinmanager.app",
        splitName: String? = null,
        versionCode: Int? = null,
        featureSplit: Boolean = false,
        configForSplit: String? = null,
        usesSplits: List<String> = emptyList(),
    ): ByteArray {
        val doc = AxmlDocument.parse(baseManifest)
        val root = doc.nodes.filterIsInstance<AxmlNode.Start>()
            .first { doc.elementName(it.element) == "manifest" }.element
        val packageAttr = doc.findAttribute(root, "package", android = false)!!
        doc.setString(packageAttr, packageName)
        if (splitName != null) {
            root.attributes += AxmlAttribute(
                namespace = -1,
                name = doc.addString("split"),
                rawValue = doc.addString(splitName),
                dataType = AxmlDocument.TYPE_STRING,
                data = doc.addString(splitName),
            )
        }
        fun addAndroidString(name: String, value: String) {
            val index = doc.addString(value)
            root.attributes += AxmlAttribute(
                namespace = doc.addString(AxmlDocument.ANDROID_NS),
                name = doc.addString(name),
                rawValue = index,
                dataType = AxmlDocument.TYPE_STRING,
                data = index,
            )
        }
        if (versionCode != null) {
            doc.findAttribute(root, "versionCode")?.let { root.attributes.remove(it) }
            root.attributes += AxmlAttribute(
                namespace = doc.addString(AxmlDocument.ANDROID_NS),
                name = doc.addString("versionCode"),
                rawValue = -1,
                dataType = 0x10,
                data = versionCode,
            )
        }
        if (featureSplit) {
            root.attributes += AxmlAttribute(
                namespace = doc.addString(AxmlDocument.ANDROID_NS),
                name = doc.addString("isFeatureSplit"),
                rawValue = -1,
                dataType = 0x12,
                data = -1,
            )
        }
        if (configForSplit != null) addAndroidString("configForSplit", configForSplit)
        if (usesSplits.isNotEmpty()) {
            val rootIndex = doc.nodes.indexOfFirst { it is AxmlNode.Start }
            var insertionIndex = rootIndex + 1
            for (dependency in usesSplits) {
                val elementName = doc.addString("uses-split")
                val attributeName = doc.addString("name")
                val value = doc.addString(dependency)
                val element = AxmlElement(
                    lineNumber = 1,
                    comment = -1,
                    namespace = -1,
                    name = elementName,
                    attributes = mutableListOf(
                        AxmlAttribute(
                            namespace = doc.addString(AxmlDocument.ANDROID_NS),
                            name = attributeName,
                            rawValue = value,
                            dataType = AxmlDocument.TYPE_STRING,
                            data = value,
                        ),
                    ),
                    idIndex = 0,
                    classIndex = 0,
                    styleIndex = 0,
                )
                doc.nodes.add(insertionIndex++, AxmlNode.Start(element))
                doc.nodes.add(insertionIndex++, AxmlNode.End(1, -1, -1, elementName))
            }
        }
        return doc.toBytes()
    }

    private fun apk(name: String, manifest: ByteArray): File =
        File(tmp.newFolder(), name).also { file ->
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zip.write(manifest)
                zip.closeEntry()
            }
        }

    @Test
    fun acceptsOneBaseAndItsUniqueSplitsInAnyInputOrder() {
        val config = apk("config.apk", manifest(splitName = "config.arm64_v8a"))
        val feature = apk("feature.apk", manifest(splitName = "feature_camera"))
        val base = apk("base.apk", manifest())

        val result = ApkSetInspector.inspect(listOf(config, feature, base))

        assertTrue(result is ApkSetInspection.Valid)
        result as ApkSetInspection.Valid
        assertEquals("com.shinmanager.app", result.apkSet.packageName)
        assertEquals(base, result.apkSet.base.file)
        assertEquals(listOf("config.arm64_v8a", "feature_camera"), result.apkSet.splits.map { it.splitName })
    }

    @Test
    fun rejectsSplitSetWithoutBaseApk() {
        val split = apk("split.apk", manifest(splitName = "config.x86"))

        assertEquals(
            ApkSetProblem.MISSING_BASE,
            (ApkSetInspector.inspect(listOf(split)) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun rejectsMultipleBaseApks() {
        val first = apk("base-one.apk", manifest())
        val second = apk("base-two.apk", manifest())

        assertEquals(
            ApkSetProblem.MULTIPLE_BASES,
            (ApkSetInspector.inspect(listOf(first, second)) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun rejectsDuplicateSplitNames() {
        val base = apk("base.apk", manifest())
        val first = apk("split-one.apk", manifest(splitName = "config.arm64"))
        val second = apk("split-two.apk", manifest(splitName = "config.arm64"))

        assertEquals(
            ApkSetProblem.DUPLICATE_SPLIT,
            (ApkSetInspector.inspect(listOf(base, first, second)) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun rejectsPackageMismatchAcrossSet() {
        val base = apk("base.apk", manifest())
        val split = apk("split.apk", manifest(packageName = "com.other.app", splitName = "config.x86"))

        assertEquals(
            ApkSetProblem.PACKAGE_MISMATCH,
            (ApkSetInspector.inspect(listOf(base, split)) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun rejectsSplitNamesThatCannotBeSafelyUsedAsOutputFileNames() {
        val base = apk("base.apk", manifest())
        val unsafe = apk("unsafe.apk", manifest(splitName = "../outside"))

        assertEquals(
            ApkSetProblem.MALFORMED_MANIFEST,
            (ApkSetInspector.inspect(listOf(base, unsafe)) as ApkSetInspection.Invalid).problem,
        )
    }


    @Test
    fun rejectsVersionCodeMismatchAcrossBaseAndSplits() {
        val base = apk("base.apk", manifest(versionCode = 10))
        val split = apk("feature.apk", manifest(splitName = "feature_camera", versionCode = 11, featureSplit = true))

        assertEquals(
            ApkSetProblem.VERSION_MISMATCH,
            (ApkSetInspector.inspect(listOf(base, split)) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun rejectsConfigurationSplitWithMissingFeatureDependency() {
        val base = apk("base.apk", manifest())
        val config = apk(
            "config.apk",
            manifest(splitName = "config.camera", configForSplit = "feature_camera"),
        )

        assertEquals(
            ApkSetProblem.MISSING_SPLIT_DEPENDENCY,
            (ApkSetInspector.inspect(listOf(base, config)) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun acceptsConfigurationSplitBoundToPresentFeatureSplit() {
        val base = apk("base.apk", manifest(versionCode = 7))
        val feature = apk(
            "feature.apk",
            manifest(splitName = "feature_camera", versionCode = 7, featureSplit = true),
        )
        val config = apk(
            "config.apk",
            manifest(splitName = "config.camera", versionCode = 7, configForSplit = "feature_camera"),
        )

        assertTrue(ApkSetInspector.inspect(listOf(config, base, feature)) is ApkSetInspection.Valid)
    }


    @Test
    fun rejectsMissingUsesSplitFeatureDependency() {
        val base = apk("base.apk", manifest())
        val feature = apk(
            "feature.apk",
            manifest(splitName = "feature_camera", featureSplit = true, usesSplits = listOf("feature_missing")),
        )

        assertEquals(
            ApkSetProblem.MISSING_SPLIT_DEPENDENCY,
            (ApkSetInspector.inspect(listOf(base, feature)) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun rejectsCyclesBetweenFeatureSplitDependencies() {
        val base = apk("base.apk", manifest())
        val first = apk(
            "feature-one.apk",
            manifest(splitName = "feature_one", featureSplit = true, usesSplits = listOf("feature_two")),
        )
        val second = apk(
            "feature-two.apk",
            manifest(splitName = "feature_two", featureSplit = true, usesSplits = listOf("feature_one")),
        )

        assertEquals(
            ApkSetProblem.SPLIT_DEPENDENCY_CYCLE,
            (ApkSetInspector.inspect(listOf(base, first, second)) as ApkSetInspection.Invalid).problem,
        )
    }


    @Test
    fun acceptsAcyclicFeatureDependencyGraphWithSharedDependency() {
        val base = apk("base.apk", manifest())
        val common = apk(
            "common.apk",
            manifest(splitName = "feature_common", featureSplit = true),
        )
        val left = apk(
            "left.apk",
            manifest(splitName = "feature_left", featureSplit = true, usesSplits = listOf("feature_common")),
        )
        val right = apk(
            "right.apk",
            manifest(splitName = "feature_right", featureSplit = true, usesSplits = listOf("feature_common")),
        )
        val top = apk(
            "top.apk",
            manifest(
                splitName = "feature_top",
                featureSplit = true,
                usesSplits = listOf("feature_left", "feature_right"),
            ),
        )

        assertTrue(
            ApkSetInspector.inspect(listOf(base, top, right, common, left)) is ApkSetInspection.Valid,
        )
    }

    @Test
    fun rejectsApkSetsAboveTheInspectionLimitBeforeOpeningFiles() {
        val base = File(tmp.newFolder(), "not-opened.apk")
        val oversized = List(ApkSetInspector.MAX_APK_FILES + 1) { base }
        assertEquals(
            ApkSetProblem.TOO_MANY_APKS,
            (ApkSetInspector.inspect(oversized) as ApkSetInspection.Invalid).problem,
        )
    }

    @Test
    fun rejectsEmptyInputAndUnreadableApk() {
        assertEquals(
            ApkSetProblem.EMPTY_SET,
            (ApkSetInspector.inspect(emptyList()) as ApkSetInspection.Invalid).problem,
        )
        val broken = File(tmp.newFolder(), "broken.apk").apply { writeText("not a zip") }
        assertEquals(
            ApkSetProblem.INVALID_APK,
            (ApkSetInspector.inspect(listOf(broken)) as ApkSetInspection.Invalid).problem,
        )
    }
}
