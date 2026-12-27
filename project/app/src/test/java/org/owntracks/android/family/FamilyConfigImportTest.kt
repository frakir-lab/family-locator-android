package org.owntracks.android.family

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.owntracks.android.model.Parser
import org.owntracks.android.model.messages.MessageConfiguration
import org.owntracks.android.preferences.InMemoryPreferencesStore
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.preferences.types.ConnectionMode
import org.owntracks.android.preferences.types.MonitoringMode

/** The configuration the family site issues (src/lib/location/qr.ts) imports into the app's settings. */
class FamilyConfigImportTest {
  private val serverConfig =
      """{"_type":"configuration","mode":3,"url":"https://family.example/api/location/owntracks","tid":"SA","monitoring":1,"cmd":true,"remoteConfiguration":true,"auth":true,"username":"sam-ab12","password":"p@ss:w/rd"}"""

  @Test
  fun `the family site's configuration sets HTTP mode, address and phone login`() {
    val preferences = Preferences(InMemoryPreferencesStore(), mock())
    val message = Parser(null).fromJson(serverConfig.toByteArray())
    assertTrue(message is MessageConfiguration)
    preferences.importConfiguration(message as MessageConfiguration)

    assertEquals(ConnectionMode.HTTP, preferences.mode)
    assertEquals("https://family.example/api/location/owntracks", preferences.url)
    assertEquals("sam-ab12", preferences.username)
    assertEquals("p@ss:w/rd", preferences.password)
    assertEquals(MonitoringMode.Significant, preferences.monitoring)
    assertEquals("SA", preferences.tid.toString())
  }
}
