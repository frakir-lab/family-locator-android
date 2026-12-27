package org.owntracks.android.family

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupLinkTest {
  private val host = "family.example"
  private val token = "AbCdEfGhIjKlMnOpQrStUvWxYz012-_9"

  @Test
  fun `a setup link to the family site gives its token`() {
    assertEquals(token, SetupLink.token("https://family.example/setup/$token", host))
    assertEquals(token, SetupLink.token("https://FAMILY.example/setup/$token/", host))
  }

  @Test
  fun `a pasted message containing the link gives its token`() {
    assertEquals(
        token,
        SetupLink.token("Connect your phone: https://family.example/setup/$token. Thanks!", host),
    )
  }

  @Test
  fun `links to other sites, other paths, plain http or bad tokens are refused`() {
    assertNull(SetupLink.token("https://evil.example/setup/$token", host))
    assertNull(SetupLink.token("https://family.example.evil.example/setup/$token", host))
    assertNull(SetupLink.token("http://family.example/setup/$token", host))
    assertNull(SetupLink.token("https://family.example:8443/setup/$token", host))
    assertNull(SetupLink.token("https://family.example/map", host))
    assertNull(SetupLink.token("https://family.example/setup/short", host))
    assertNull(SetupLink.token("https://family.example/setup/$token/extra", host))
    assertNull(SetupLink.token("", host))
    assertNull(SetupLink.token(null, host))
  }
}
