package app.carsound

import java.io.*
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket

/**
 * SPAKE2 на Ed25519 — точь-в-точь как в BoringSSL (crypto/curve25519/spake25519.cc), которым пользуется adbd при сопряжении
 * по коду: закрытое число ×8, «заплатка» пароля до кратного 8, точки M и N из «edwards25519 point generation seed (M/N)»,
 * ключ — SHA-512 от имён, сообщений, общей точки и хеша пароля (каждое с длиной 8 байт LE впереди).
 */
class Spake2(private val alice: Boolean, private val myName: ByteArray, private val theirName: ByteArray, rnd: ByteArray? = null) {
    companion object {
        val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        val L: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
        private val D: BigInteger = BigInteger.valueOf(-121665).mod(P).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
        private val D2 = D.shiftLeft(1).mod(P)
        private val I: BigInteger = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
        class Pt(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)
        private fun m(a: BigInteger) = a.mod(P)
        fun add(a: Pt, b: Pt): Pt { val A = m((a.y - a.x) * (b.y - b.x)); val B = m((a.y + a.x) * (b.y + b.x)); val C = m(a.t * D2 * b.t); val Dd = m(a.z * BigInteger.valueOf(2) * b.z)
            val E = B - A; val F = Dd - C; val G = Dd + C; val H = B + A; return Pt(m(E * F), m(G * H), m(F * G), m(E * H)) }
        fun neg(a: Pt) = Pt(m(a.x.negate()), a.y, a.z, m(a.t.negate()))
        val ZERO = Pt(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
        fun mul(k: BigInteger, p0: Pt): Pt { var r = ZERO; var q = p0; var n = k; while (n.signum() > 0) { if (n.testBit(0)) r = add(r, q); q = add(q, q); n = n.shiftRight(1) }; return r }
        private fun affine(x: BigInteger, y: BigInteger) = Pt(m(x), m(y), BigInteger.ONE, m(x * y))
        fun encode(p: Pt): ByteArray { val zi = p.z.modInverse(P); val x = m(p.x * zi); val y = m(p.y * zi); val b = AdbKey.le(y, 32); if (x.testBit(0)) b[31] = (b[31].toInt() or 0x80).toByte(); return b }
        /** Разбор точки (как decodepoint в ed25519.py / x25519_ge_frombytes_vartime): null — не на кривой. */
        fun decode(s: ByteArray): Pt? { val yb = s.copyOf(); val sign = (yb[31].toInt() shr 7) and 1; yb[31] = (yb[31].toInt() and 0x7f).toByte()
            val y = BigInteger(1, yb.reversedArray()); if (y >= P) return null
            val yy = m(y * y); val xx = m((yy - BigInteger.ONE) * (D * yy + BigInteger.ONE).modInverse(P))
            var x = xx.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
            if (m(x * x - xx).signum() != 0) x = m(x * I)
            if (m(x * x - xx).signum() != 0) return null
            if (x.testBit(0) != (sign == 1)) x = m(x.negate())
            if (x.signum() == 0 && sign == 1) return null
            return affine(x, y) }
        private fun gen(seed: String): Pt { var v = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray()); while (true) { decode(v)?.let { return it }; v = MessageDigest.getInstance("SHA-256").digest(v) } }
        val B: Pt by lazy { val y = m(BigInteger.valueOf(4) * BigInteger.valueOf(5).modInverse(P)); decode(AdbKey.le(y, 32))!! }
        val M: Pt by lazy { gen("edwards25519 point generation seed (M)") }
        val N: Pt by lazy { gen("edwards25519 point generation seed (N)") }
        fun leInt(b: ByteArray) = BigInteger(1, b.reversedArray())
    }
    private val priv: BigInteger; private lateinit var pwHash: ByteArray; private lateinit var myMsg: ByteArray
    init { val r = rnd ?: ByteArray(64).also { SecureRandom().nextBytes(it) }; priv = leInt(r).mod(L).shiftLeft(3) }
    private var pws: BigInteger = BigInteger.ZERO
    fun msg(password: ByteArray): ByteArray {
        pwHash = MessageDigest.getInstance("SHA-512").digest(password)
        var s = leInt(pwHash).mod(L)
        if (s.testBit(0)) s += L; if (s.testBit(1)) s += L.shiftLeft(1); if (s.testBit(2)) s += L.shiftLeft(2)
        pws = s
        myMsg = encode(add(mul(priv, B), mul(s, if (alice) M else N))); return myMsg }
    /** Общий ключ 64 байта; null — сообщение собеседника не точка на кривой. */
    fun key(their: ByteArray): ByteArray? {
        if (their.size != 32) return null; val q = decode(their) ?: return null
        val dh = encode(mul(priv, add(q, neg(mul(pws, if (alice) N else M)))))
        val sha = MessageDigest.getInstance("SHA-512")
        fun up(b: ByteArray) { sha.update(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(b.size.toLong()).array()); sha.update(b) }
        if (alice) { up(myName); up(theirName); up(myMsg); up(their) } else { up(theirName); up(myName); up(their); up(myMsg) }
        up(dh); up(pwHash); return sha.digest() }
}

/**
 * Сопряжение по коду (Android 11+, «Отладка по Wi-Fi» → «Подключить устройство с кодом»), как adb pair:
 * TLS 1.3 с нашим сертификатом → пароль = код + 64 байта экспорта ключей TLS («adb-label\0») → SPAKE2 → AES-128-GCM
 * (ключ — HKDF-SHA256 «adb pairing_auth aes-128-gcm key») → обмен PeerInfo (наш открытый ключ adb). После этого adbd
 * доверяет нашему ключу и пускает по TLS без вопросов.
 */
object AdbPair {
    val CLIENT = "adb pair client\u0000".toByteArray(); val SERVER = "adb pair server\u0000".toByteArray()
    /** Экспорт ключей TLS: Android 12+ — SSLSockets (открыт в SDK с API 31); Android 11 — тот же Conscrypt платформы, где метод
     *  есть, но ещё не открыт (через отражение; закрыт прошивкой — честное сообщение). В тестах можно подменить. */
    @Volatile var ekm: (SSLSocket) -> ByteArray = { s ->
        if (android.os.Build.VERSION.SDK_INT >= 31) android.net.ssl.SSLSockets.exportKeyingMaterial(s, "adb-label\u0000", null, 64) ?: throw IOException("TLS не отдал ключи сопряжения")
        else (try { Class.forName("com.android.org.conscrypt.Conscrypt").getMethod("exportKeyingMaterial", SSLSocket::class.java, String::class.java, ByteArray::class.java, Int::class.javaPrimitiveType)
                .invoke(null, s, "adb-label\u0000", null, 64) as? ByteArray } catch (e: Throwable) { null })
            ?: throw IOException("на этом Android 11 прошивка не даёт сопряжение кодом — подключи adb по сети (порт 5555) или один раз Shizuku") }
    fun hkdf(ikm: ByteArray, info: ByteArray, len: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256"); mac.init(SecretKeySpec(ByteArray(32), "HmacSHA256")); val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256")); val out = ByteArrayOutputStream(); var t = ByteArray(0); var i = 1
        while (out.size() < len) { mac.update(t); mac.update(info); mac.update(i.toByte()); t = mac.doFinal(); out.write(t); i++ }
        return out.toByteArray().copyOf(len) }
    private fun gcm(key: ByteArray, seq: Long, enc: Boolean, data: ByteArray): ByteArray { val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(seq).array()
        return Cipher.getInstance("AES/GCM/NoPadding").run { init(if (enc) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); doFinal(data) } }
    private fun writePkt(o: OutputStream, type: Int, b: ByteArray) { o.write(ByteBuffer.allocate(6).put(1).put(type.toByte()).putInt(b.size).array()); o.write(b); o.flush() }
    private fun readPkt(i: InputStream, type: Int): ByteArray { val h = DataInputStream(i); val v = h.readUnsignedByte(); val t = h.readUnsignedByte(); val n = h.readInt()
        if (v != 1) throw IOException("сопряжение: версия $v"); if (t != type) throw IOException("сопряжение: пакет $t вместо $type"); if (n <= 0 || n > 16384) throw IOException("сопряжение: размер $n")
        return ByteArray(n).also { h.readFully(it) } }
    /** Сопрячь: host:port — из окна «Подключить устройство с кодом», code — 6 цифр оттуда же. Бросает IOException с причиной. */
    fun pair(host: String, port: Int, code: String, keyName: String, timeoutMs: Int = 8000) {
        val raw = Socket(); raw.connect(InetSocketAddress(host, port), timeoutMs); raw.soTimeout = 15000
        val s = AdbKey.tls(raw, host, port)
        try {
            val pw = code.trim().toByteArray() + ekm(s)
            val sp = Spake2(true, CLIENT, SERVER); val o = s.outputStream; val i = s.inputStream
            writePkt(o, 0, sp.msg(pw))
            val k = sp.key(readPkt(i, 0)) ?: throw IOException("сопряжение: ответ не точка на кривой")
            val aes = hkdf(k, "adb pairing_auth aes-128-gcm key".toByteArray(), 16)
            val info = ByteArray(8192); info[0] = 0; val pub = AdbKey.adbPublic(keyName).toByteArray(); System.arraycopy(pub, 0, info, 1, minOf(pub.size, 8190))
            writePkt(o, 1, gcm(aes, 0, true, info))
            val theirs = try { gcm(aes, 0, false, readPkt(i, 1)) } catch (e: javax.crypto.AEADBadTagException) { throw IOException("неверный код") }
            if (theirs.size != 8192) throw IOException("сопряжение: странный ответ")
        } catch (e: EOFException) { throw IOException("неверный код или окно сопряжения закрыто") } finally { runCatching { s.close() } }
    }
}
