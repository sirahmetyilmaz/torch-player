package com.recthor.torchplayer.ui.platform

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class AndroidTvManifestTest {
    @Test
    fun `manifest declares optional leanback touchscreen and TV banner`() {
        val document = manifestDocument()
        val features = document.getElementsByTagName("uses-feature").asElements()

        assertOptionalFeature(features, "android.software.leanback")
        assertOptionalFeature(features, "android.hardware.touchscreen")
        val application = document.getElementsByTagName("application").item(0) as Element
        assertEquals("@drawable/tv_banner", application.androidAttribute("banner"))
    }

    @Test
    fun `main activity retains phone launcher and adds leanback launcher`() {
        val document = manifestDocument()
        val activity = document.getElementsByTagName("activity").asElements()
            .first { it.androidAttribute("name") == ".MainActivity" }
        val categories = activity.getElementsByTagName("category").asElements()
            .map { it.androidAttribute("name") }

        assertTrue("android.intent.category.LAUNCHER" in categories)
        assertTrue("android.intent.category.LEANBACK_LAUNCHER" in categories)
    }

    private fun assertOptionalFeature(features: List<Element>, name: String) {
        val feature = features.firstOrNull { it.androidAttribute("name") == name }
        assertNotNull("$name bildirimi bulunamadı", feature)
        assertEquals("false", requireNotNull(feature).androidAttribute("required"))
    }

    private fun manifestDocument() = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
        requireNotNull(
            sequenceOf(
                File("src/main/AndroidManifest.xml"),
                File("app/src/main/AndroidManifest.xml"),
            ).firstOrNull(File::isFile),
        ) { "AndroidManifest.xml bulunamadı" },
    )

    private fun org.w3c.dom.NodeList.asElements(): List<Element> =
        (0 until length).mapNotNull { item(it) as? Element }

    private fun Element.androidAttribute(name: String): String =
        getAttribute("android:$name")
}
