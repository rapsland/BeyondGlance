package de.rapsland.huaweiwatch

import de.rapsland.huaweiwatch.data.NotificationDefaults
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDefaultsTest {
    @Test
    fun whatsappEnabledByDefaultWithoutOverride() {
        assertTrue(NotificationDefaults.isEnabled("com.whatsapp", emptyMap()))
    }

    @Test
    fun unknownPackageDisabledByDefaultWithoutOverride() {
        assertFalse(NotificationDefaults.isEnabled("com.example.x", emptyMap()))
    }

    @Test
    fun overrideFalseDisablesDefaultAllowedPackage() {
        assertFalse(NotificationDefaults.isEnabled("com.whatsapp", mapOf("com.whatsapp" to false)))
    }

    @Test
    fun overrideTrueEnablesUnknownPackage() {
        assertTrue(NotificationDefaults.isEnabled("com.example.x", mapOf("com.example.x" to true)))
    }
}
