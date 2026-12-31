package cn.guoyujie666.music.compose.wearsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanDeviceNameTest {
    @Test fun prefersSystemNameOverModel() {
        assertEquals("小米 17 Pro Max", chooseLanDeviceName(
            listOf({ " 小米 17 Pro Max " }, { error("lower priority must not run") }), "Phone"))
        assertEquals("我的手表", chooseLanDeviceName(
            listOf({ throw SecurityException() }, { "  " }, { "我的手表" }, { "OWW251" }), "Watch"))
    }

    @Test fun hyperOsUsesNicknameInsteadOfMarketingName() {
        assertEquals("我的 Xiaomi 17 Pro Max", choosePlatformLanName(true, "2500TEST",
            { "Xiaomi 17 Pro Max" }, { "我的 Xiaomi 17 Pro Max" }, "Phone"))
        assertEquals("我的 Xiaomi 17 Pro Max", choosePlatformLanName(true, "2500TEST",
            { "Xiaomi 17 Pro Max" },
            { chooseLanDeviceName(listOf({ throw SecurityException() }, { "我的 Xiaomi 17 Pro Max" }), "Phone") },
            "Phone"))
    }

    @Test fun respectsStandardCustomNameAndDeniedBluetoothPermission() {
        assertEquals("自定义手机", choosePlatformLanName(false, "Model",
            { "自定义手机" }, { "别的蓝牙名" }, "Phone"))
        assertEquals("默认手机", choosePlatformLanName(true, "Model",
            { "默认手机" }, { throw SecurityException() }, "Phone"))
        assertEquals("我的手表", choosePlatformLanName(false, "Model",
            { "Model" }, { "我的手表" }, "Watch"))
        assertEquals("Watch", choosePlatformLanName(false, null, { null }, { null }, "Watch"))
    }

    @Test fun fallsBackWithoutRequiringPermissions() {
        assertEquals("Mi Watch", chooseLanDeviceName(listOf({ null }, { "unknown" }, { "Mi Watch" }), "Watch"))
        assertEquals("LX Music Watch", chooseLanDeviceName(listOf({ null }, { "null" }, { " " }), "LX Music Watch"))
    }

    @Test fun namesAreSafeAndUnicodeIsNotSplit() {
        assertEquals("我的手表", cleanLanDeviceName("\n我的手表\r"))
        val emojiName = "A".repeat(127) + "📱"
        assertEquals("A".repeat(127), cleanLanDeviceName(emojiName))
        val name = "测试📱".repeat(30)
        val label = limitNameUtf8(name, 54)
        assertTrue(label.toByteArray(Charsets.UTF_8).size <= 54)
        assertTrue(name.startsWith(label))
        assertTrue(label.lastOrNull()?.isHighSurrogate() != true)
    }
}
