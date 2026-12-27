package org.owntracks.android.family

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class FamilySetupApiTest {
  private val server = MockWebServer()
  private val token = "AbCdEfGhIjKlMnOpQrStUvWxYz012-_9"
  private lateinit var api: FamilySetupApi

  @Before
  fun setUp() {
    server.start()
    api = FamilySetupApi(server.url("/").toString())
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  @Test
  fun `issue posts to the setup link API and returns the configuration`() = runTest {
    server.enqueue(
        MockResponse()
            .setBody("""{"ok":true,"configJson":"{\"_type\":\"configuration\"}","issuedAt":"2026-12-20T10:00:00.000Z"}"""),
    )
    val result = api.issue(token)
    assertEquals(
        FamilySetupApi.Result.Ok(
            FamilySetupApi.Issued("""{"_type":"configuration"}""", "2026-12-20T10:00:00.000Z"),
        ),
        result,
    )
    val request = server.takeRequest()
    assertEquals("POST", request.method)
    assertEquals("/api/location/phone-setup/$token", request.path)
  }

  @Test
  fun `an expired link gives a friendly message`() = runTest {
    server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"x"}"""))
    assertEquals(FamilySetupApi.Result.Failed(FamilySetupApi.EXPIRED_ERROR), api.issue(token))
  }

  @Test
  fun `the server's own message is shown for other errors, and junk replies are handled`() = runTest {
    server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"Try again soon."}"""))
    assertEquals(FamilySetupApi.Result.Failed("Try again soon."), api.issue(token))
    server.enqueue(MockResponse().setResponseCode(200).setBody("not json"))
    assertEquals(FamilySetupApi.Result.Failed(FamilySetupApi.GENERIC_ERROR), api.issue(token))
  }

  @Test
  fun `info reads the name, family and last location time`() = runTest {
    server.enqueue(
        MockResponse()
            .setBody("""{"ok":true,"name":"Sam","familyName":"Smiths","lastReceivedAt":null}"""),
    )
    assertEquals(FamilySetupApi.Result.Ok(FamilySetupApi.Info("Sam", "Smiths", null)), api.info(token))
    assertEquals("GET", server.takeRequest().method)
  }

  @Test
  fun `no connection gives the offline message`() = runTest {
    server.shutdown()
    assertEquals(FamilySetupApi.Result.Failed(FamilySetupApi.OFFLINE_ERROR), api.issue(token))
  }
}
