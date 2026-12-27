package org.owntracks.android.family

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Reads the family server's alerts. They are encrypted for this phone alone (Web Push, RFC 8291), so
 * Google, which carries them, can't read names or places.
 */
object FamilyPushCrypto {
  /** [privateKey] is PKCS#8; [publicKey] the 65-byte point and [auth] the 16 bytes the server gets. */
  class Keys(val privateKey: ByteArray, val publicKey: ByteArray, val auth: ByteArray)

  fun newKeys(): Keys {
    val pair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val point = (pair.public as ECPublicKey).w
    return Keys(
        pair.private.encoded,
        byteArrayOf(4) + point.affineX.to32Bytes() + point.affineY.to32Bytes(),
        ByteArray(16).also { SecureRandom().nextBytes(it) },
    )
  }

  /** @throws java.security.GeneralSecurityException or [IllegalArgumentException] if it isn't for this phone. */
  fun decrypt(body: ByteArray, keys: Keys): String {
    require(body.size > 21) { "Too short" }
    val salt = body.copyOfRange(0, 16)
    val idLength = body[20].toInt() and 0xff
    require(idLength == 65 && body.size > 21 + 65 + 16) { "Unexpected header" }
    val serverPublic = body.copyOfRange(21, 86)
    require(serverPublic[0] == 4.toByte()) { "Unexpected key" }

    val factory = KeyFactory.getInstance("EC")
    val private = factory.generatePrivate(PKCS8EncodedKeySpec(keys.privateKey)) as ECPrivateKey
    val point = ECPoint(BigInteger(1, serverPublic.copyOfRange(1, 33)), BigInteger(1, serverPublic.copyOfRange(33, 65)))
    val shared =
        KeyAgreement.getInstance("ECDH").run {
          init(private)
          doPhase(factory.generatePublic(ECPublicKeySpec(point, private.params)), true)
          generateSecret()
        }
    val ikm = hkdf(keys.auth, shared, "WebPush: info\u0000".ascii() + keys.publicKey + serverPublic, 32)
    val key = hkdf(salt, ikm, "Content-Encoding: aes128gcm\u0000".ascii(), 16)
    val nonce = hkdf(salt, ikm, "Content-Encoding: nonce\u0000".ascii(), 12)
    val padded =
        Cipher.getInstance("AES/GCM/NoPadding").run {
          init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
          doFinal(body, 86, body.size - 86)
        }
    val end = padded.indexOfLast { it != 0.toByte() }
    require(end >= 0 && padded[end] == 2.toByte()) { "Missing end mark" }
    return String(padded, 0, end, Charsets.UTF_8)
  }

  private fun hkdf(salt: ByteArray, input: ByteArray, info: ByteArray, length: Int): ByteArray =
      hmac(hmac(salt, input), info + 1).copyOf(length)

  private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
      Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
      }

  private fun String.ascii() = toByteArray(Charsets.US_ASCII)

  private fun BigInteger.to32Bytes(): ByteArray {
    val raw = toByteArray()
    val trimmed = if (raw.size > 32) raw.copyOfRange(raw.size - 32, raw.size) else raw
    return ByteBuffer.allocate(32).apply { position(32 - trimmed.size) }.put(trimmed).array()
  }
}
