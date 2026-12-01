package io.github.langkurst.ruru.vendors.logitech

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * strings_logitech.xml in each language folder: the same keys everywhere, and English text equal to
 * what the Logitech code puts in its control, notes and refusals, so the screen can swap in the
 * person's language by key. (The app's StringsTest checks lengths, placeholders and backslashes.)
 */
class LogitechStringsTest {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }
    private val resources = File(root, "app/shared/src/commonMain/composeResources")
    private val languages = listOf("de", "es", "fr", "it", "nl", "pt-rBR", "ja", "zh-rCN", "ko", "pl")

    private fun load(folder: String, file: String = "strings_logitech.xml"): Map<String, String> {
        val f = File(resources, "$folder/$file")
        assertTrue(f.isFile, "$folder/$file is missing")
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val nodes = factory.newDocumentBuilder().parse(f).documentElement.childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? org.w3c.dom.Element }.associate { it.getAttribute("name") to it.textContent }
    }

    private val english = load("values")

    @Test fun `every language has exactly the English keys`() {
        for (l in languages) assertEquals(english.keys.sorted(), load("values-$l").keys.sorted(), "values-$l")
    }

    @Test fun `the English text is the code's own`() {
        assertEquals("Sidetone", english.getValue(LogitechStrings.TITLE.getValue(LogitechStateMapping.SIDETONE)))
        assertEquals(LogitechStateMapping.SIDETONE_HINT, english.getValue(LogitechStrings.HINT.getValue(LogitechStateMapping.SIDETONE)))
        for ((text, key) in LogitechStrings.NOTES) assertEquals(text, english.getValue(key), key)
        for (key in listOf(
            LogitechStrings.MESSAGE_NO_ANSWER, LogitechStrings.MESSAGE_OLD_PROTOCOL, LogitechStrings.MESSAGE_NO_FEATURES,
            LogitechStrings.MESSAGE_NOT_HEADSET, LogitechStrings.MESSAGE_HIDRAW_PERMISSION,
        )) assertTrue(english.getValue(key).isNotBlank(), key)
        // The title key is what the screen looks up: vendor_ plus the control id.
        assertEquals("vendor_${LogitechStateMapping.SIDETONE}", LogitechStrings.TITLE.getValue(LogitechStateMapping.SIDETONE))
    }

    @Test fun `the two new reasons in the support table have their sentences`() {
        val lab = load("values", "strings_lab.xml")
        assertTrue(lab.getValue("support_why_usb_android").startsWith("Not possible yet"))
        assertTrue(lab.getValue("support_why_usb_iphone").startsWith("Not possible"))
    }

    @Test fun `the Linux udev rule opens exactly the headsets in the model table, nothing else of Logitech's`() {
        val rule = File(root, "packaging/linux/70-ruru-logitech.rules").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(rule.all { "ATTRS{idVendor}==\"046d\"" in it && "ATTRS{idProduct}==" in it && "TAG+=\"uaccess\"" in it }, "every line names a product")
        val ids = rule.map { Regex("idProduct}==\"([0-9a-f]{4})\"").find(it)!!.groupValues[1].toInt(16) }.toSet()
        assertEquals(LogitechModel.entries.flatMap { it.productIds }.toSet(), ids)
    }
}
