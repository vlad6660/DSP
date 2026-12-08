package app.carsound

import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Встроенный ADB: SPAKE2 совпадает с BoringSSL (вектор снят с настоящего BoringSSL в роли сервера adbd),
 *  открытый ключ в формате adb (n0inv, R²), подпись токена AUTH, самоподписанный сертификат, HKDF. */
class AdbTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    @Test fun spake2MatchesBoringSsl() {
        val rnd = ByteArray(64) { (it * 37 + 11).toByte() }; val pw = "482913".toByteArray() + ByteArray(64) { (it * 7 + 3).toByte() }
        val s = Spake2(true, AdbPair.CLIENT, AdbPair.SERVER, rnd); s.msg(pw)
        val k = s.key(hex("217fde044ae1a3cbc7e7276feb30205d0e5cf0643511bdb583c01e725815c0ba"))!!
        assertEquals("1ad4e61a5fb4c98e827e931dc14125727af75372cf6b1277d2dcdb8ade36f3cf019995b3d1f68496857ce96362635c266936dcf39b72e884ddb0492fe0da6099", hex(k))
        assertEquals("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e", hex(Spake2.encode(Spake2.M)))
        assertNull(s.key(ByteArray(31)))                               // не 32 байта — отказ
    }
    @Test fun keyFormatAndSignature() {
        val dir = createTempDir("adbkey"); AdbKey.load(dir)
        val pub = AdbKey.adbPublic("DSP@test"); assertTrue(pub.endsWith(" DSP@test"))
        val raw = java.util.Base64.getDecoder().decode(pub.substringBefore(' ')); assertEquals(524, raw.size)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN); assertEquals(64, bb.int); val n0inv = bb.int.toLong() and 0xffffffffL
        val n = BigInteger(1, raw.copyOfRange(8, 264).reversedArray()); val rr = BigInteger(1, raw.copyOfRange(264, 520).reversedArray())
        assertEquals(0xffffffffL, (n.mod(BigInteger.ONE.shiftLeft(32)).toLong() * n0inv) and 0xffffffffL)   // n0 · n0inv = −1 (mod 2³²)
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(n), rr)
        assertEquals(n, (AdbKey.cert().publicKey as java.security.interfaces.RSAPublicKey).modulus)            // сертификат — с тем же ключом
        val tok = ByteArray(20) { it.toByte() }; val sig = AdbKey.signToken(tok)
        val dec = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding").run { init(javax.crypto.Cipher.DECRYPT_MODE, AdbKey.cert().publicKey); doFinal(sig) }
        assertArrayEquals(tok, dec.copyOfRange(dec.size - 20, dec.size)); assertEquals(35, dec.size)            // DigestInfo SHA-1 + токен
        // ключ сохраняется: второй запуск — тот же
        val again = AdbKey.adbPublic("DSP@test"); assertEquals(pub, again); dir.deleteRecursively()
    }
    @Test fun hkdfRfc5869() {   // RFC 5869, тест 3 (пустые соль и info)
        val okm = AdbPair.hkdf(hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"), ByteArray(0), 42)
        assertEquals("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8", hex(okm))
    }
}
