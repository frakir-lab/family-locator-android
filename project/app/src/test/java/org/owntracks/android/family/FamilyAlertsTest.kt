package org.owntracks.android.family

import java.io.File
import java.util.Base64
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FamilyAlertsTest {
  @get:Rule val folder = TemporaryFolder()

  private fun String.bytes() = Base64.getUrlDecoder().decode(this)

  // Made by the server's own code (src/lib/location/push.ts) for a throwaway key.
  private val keys =
      FamilyPushCrypto.Keys(
          "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgtjL-FFEkQbQ4P6DuM1yiCQQEXCp95hYJzeIu4Zz0dyahRANCAASYJM3D0jbPK8YW3daDth6mLLBNhh7w68URAKyMosO7Ea8UyqOaloUsQbEEqltGvWPiHIohJcCXb-1oGZ_edo6l".bytes(),
          "BJgkzcPSNs8rxhbd1oO2HqYssE2GHvDrxREArIyiw7sRrxTKo5qWhSxBsQSqW0a9Y-IciiElwJdv7WgZn952jqU".bytes(),
          "CQkJCQkJCQkJCQkJCQkJCQ".bytes(),
      )
  private val push =
      "dpZSLSwR2l4D3-whkcqlWgAAEABBBEYsXVwe0dnYwUOUbyW9-B9xoxqwFpr2GPZ6Faxo9zhMOaWxZyFFWyeWPW3wWrvFXsQHv2bPzTZ07lgliiBTcN0_52jOUmtUInIBbK_hrkJDm-F9G9ZqNQ4-DWYJF8UGg4B2U-D0z9EwSL6lDzbzUqpgINi74fEWB-889JeP6EWkNiFzAnqPraOTG_AjmyAxn-kOIaZCbRLE798vUu77F7f6_qp8uyk_l1WbQobGaCH-oActDDh2P6OFOzRKUCH3-Fwy1imWmh6YxXDP".bytes()

  @Test
  fun `reads an alert the server encrypted`() {
    val alert = FamilyAlert.parse(FamilyPushCrypto.decrypt(push, keys))
    assertEquals(
        FamilyAlert("a1", "r1", "sos", "Test family", "🚨 SOS from Maya", "/map?person=m1", 1000),
        alert,
    )
  }

  @Test
  fun `refuses a changed alert and one for another phone`() {
    val changed = push.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
    assertThrows(Exception::class.java) { FamilyPushCrypto.decrypt(changed, keys) }
    assertThrows(Exception::class.java) { FamilyPushCrypto.decrypt(push, FamilyPushCrypto.newKeys()) }
    assertThrows(IllegalArgumentException::class.java) { FamilyPushCrypto.decrypt(ByteArray(10), keys) }
  }

  @Test
  fun `new keys have the sizes the server asks for`() {
    repeat(20) {
      val fresh = FamilyPushCrypto.newKeys()
      assertEquals(65, fresh.publicKey.size)
      assertEquals(16, fresh.auth.size)
    }
  }

  @Test
  fun `takes only the address it asked for`() {
    assertEquals("abc:DEF", FamilyAlerts.pushToken("|ID|id1|:abc:DEF", "id1"))
    assertEquals("abc:DEF", FamilyAlerts.pushToken("|ID|id1|abc:DEF", "id1"))
    assertNull(FamilyAlerts.pushToken("|ID|id2|:abc", "id1"))
    assertNull(FamilyAlerts.pushToken(null, "id1"))
    assertNull(FamilyAlerts.pushToken("|ID||:abc", ""))
  }

  @Test
  fun `siren only for a recent SOS`() {
    val hour = 60 * 60_000L
    val sos = FamilyAlert(id = "a", kind = "sos", at = 10 * hour)
    assertTrue(FamilyAlertNotifier.soundsSiren(sos, 10 * hour + 5_000))
    assertFalse(FamilyAlertNotifier.soundsSiren(sos, 12 * hour))
    assertFalse(FamilyAlertNotifier.soundsSiren(sos.copy(kind = "place"), 10 * hour))
    assertEquals(FamilyAlertChannels.OTHER, FamilyAlertNotifier.channelFor(sos, 12 * hour))
    assertEquals(FamilyAlertChannels.PLACES, FamilyAlertNotifier.channelFor(sos.copy(kind = "place"), 0))
  }

  @Test
  fun `siren raises a low alarm volume and leaves a loud one`() {
    assertEquals(6, FamilySiren.neededVolume(1, 7))
    assertEquals(12, FamilySiren.neededVolume(0, 15))
    assertNull(FamilySiren.neededVolume(7, 7))
  }

  @Test
  fun `remembers shown alerts after a restart`() {
    val file = File(folder.root, "alerts.json")
    assertTrue(FamilyAlertStore(file).markShown("a"))
    val again = FamilyAlertStore(file)
    assertFalse(again.markShown("a"))
    assertTrue(again.markShown("b"))
    assertEquals(listOf("a", "b"), FamilyAlertStore(file).read().shownIds)
  }

  @Test
  fun `a damaged file starts over`() {
    val file = File(folder.root, "alerts.json").apply { writeText("{oops") }
    assertEquals(FamilyAlertState(), FamilyAlertStore(file).read())
  }

  @Test
  fun `tells the server what it showed and gets what is waiting`() = runTest {
    val server = MockWebServer().apply { start() }
    server.enqueue(
        MockResponse()
            .setBody(
                """{"vapidPublicKey":"K","renew":true,"pushReady":false,"new":1,"alerts":[{"id":"x","receipt":"r","kind":"place","title":"T","body":"B","url":"/map","at":5}]}"""))
    server.enqueue(MockResponse().setResponseCode(401))
    val api = FamilyAlertsApi(server.url("/").toString())
    val state = FamilyAlertState(publicKey = "P", auth = "A", check = "c", receipts = listOf("r0"))
    val reply = api.sync("me", "pw", state, notifications = true, appVersion = "1.2.0")
    assertEquals(FamilyAlertsApi.Reply("K", listOf(FamilyAlert("x", "r", "place", "T", "B", "/map", 5)), renew = true), reply)
    val request = server.takeRequest()
    assertEquals("/api/location/alerts/phone", request.path)
    assertEquals("Basic bWU6cHc=", request.getHeader("Authorization"))
    assertEquals(
        """{"p256dh":"P","auth":"A","notifications":true,"appVersion":"1.2.0","check":"c","shown":["r0"]}""",
        request.body.readUtf8(),
    )
    assertNull(api.sync("me", "pw", state, notifications = true, appVersion = "1.2.0"))
    server.shutdown()
  }
}
