package app.carsound

import java.io.*
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.*
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.net.ssl.*

/**
 * Встроенный ADB — своя замена Shizuku: приложение само подключается к adbd своей магнитолы/телефона (как компьютер с adb)
 * и получает права оболочки (uid 2000) — те же, что даёт Shizuku. Здесь — протокол (как в AOSP packages/modules/adb):
 * ключ RSA и сертификат, пакеты CNXN/AUTH/STLS/OPEN/OKAY/WRTE/CLSE, TLS (отладка по Wi-Fi, Android 11+), shell v2.
 * Сопряжение по коду — [AdbPair], поиск портов и запуск команд — [AdbLocal].
 */
object AdbKey {
    private var priv: PrivateKey? = null; private var pub: java.security.interfaces.RSAPublicKey? = null; private var certDer: ByteArray? = null
    /** Ключ один на установку: лежит в личной папке приложения (adb запоминает его после «Разрешить» / сопряжения). */
    @Synchronized fun load(dir: File) {
        if (priv != null) return
        val fk = File(dir, "adbkey"); val fp = File(dir, "adbkey.x509"); val fc = File(dir, "adbkey.crt")
        val kf = KeyFactory.getInstance("RSA")
        if (fk.isFile && fp.isFile) runCatching { priv = kf.generatePrivate(PKCS8EncodedKeySpec(fk.readBytes())); pub = kf.generatePublic(X509EncodedKeySpec(fp.readBytes())) as java.security.interfaces.RSAPublicKey }
        if (priv == null || pub == null) { dir.mkdirs()
            val g = KeyPairGenerator.getInstance("RSA"); g.initialize(java.security.spec.RSAKeyGenParameterSpec(2048, java.security.spec.RSAKeyGenParameterSpec.F4)); val kp = g.generateKeyPair()
            priv = kp.private; pub = kp.public as java.security.interfaces.RSAPublicKey; fk.writeBytes(kp.private.encoded); fp.writeBytes(kp.public.encoded); fc.delete() }
        certDer = if (fc.isFile) fc.readBytes() else selfSigned(priv!!, pub!!).also { fc.writeBytes(it) }
    }
    fun privateKey() = priv!!
    fun cert(): X509Certificate = java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certDer!!)) as X509Certificate
    /** Открытый ключ в виде adb (android_pubkey_encode → base64) + имя: так он ложится в /data/misc/adb/adb_keys. */
    fun adbPublic(name: String): String {
        val n = pub!!.modulus; val e = pub!!.publicExponent.toInt(); val words = 64
        val r32 = BigInteger.ONE.shiftLeft(32); val n0inv = r32.subtract(n.mod(r32).modInverse(r32)).toLong()
        val rr = BigInteger.ONE.shiftLeft(4096).mod(n)
        val bb = ByteBuffer.allocate(4 + 4 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(words); bb.putInt(n0inv.toInt()); bb.put(le(n, 256)); bb.put(le(rr, 256)); bb.putInt(e)
        return java.util.Base64.getEncoder().encodeToString(bb.array()) + " " + name }
    /** Подпись токена AUTH: adb подписывает 20 байт как готовый SHA-1 (PKCS#1 v1.5 с префиксом DigestInfo SHA-1). */
    fun signToken(token: ByteArray): ByteArray = Signature.getInstance("NONEwithRSA").run { initSign(priv); update(SHA1_PREFIX + token); sign() }
    private val SHA1_PREFIX = byteArrayOf(0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14)
    fun le(x: BigInteger, len: Int): ByteArray { val b = x.toByteArray(); val o = ByteArray(len); for (i in 0 until len) { val j = b.size - 1 - i; if (j >= 0) o[i] = b[j] }; return o }

    // ---- самоподписанный сертификат X.509 v3 (sha256WithRSA) для TLS: сервер adb принимает любой, сверяет только ключ ----
    private fun der(tag: Int, body: ByteArray): ByteArray { val l = body.size
        val len = when { l < 0x80 -> byteArrayOf(l.toByte()); l < 0x100 -> byteArrayOf(0x81.toByte(), l.toByte()); l < 0x10000 -> byteArrayOf(0x82.toByte(), (l shr 8).toByte(), l.toByte()); else -> byteArrayOf(0x83.toByte(), (l shr 16).toByte(), (l shr 8).toByte(), l.toByte()) }
        return byteArrayOf(tag.toByte()) + len + body }
    private fun seq(vararg p: ByteArray) = der(0x30, p.fold(ByteArray(0)) { a, b -> a + b })
    private fun oid(vararg v: Int): ByteArray { val o = ByteArrayOutputStream(); o.write(40 * v[0] + v[1])
        for (x in v.drop(2)) { val st = ArrayList<Int>(); var y = x; do { st.add(y and 0x7f); y = y ushr 7 } while (y > 0); for (i in st.indices.reversed()) o.write(st[i] or (if (i > 0) 0x80 else 0)) }
        return der(0x06, o.toByteArray()) }
    private fun utc(t: Long): ByteArray = der(0x17, java.text.SimpleDateFormat("yyMMddHHmmss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(t)).toByteArray())
    private fun name(cn: String) = seq(der(0x31, seq(oid(2, 5, 4, 3), der(0x0c, cn.toByteArray()))))
    private fun selfSigned(k: PrivateKey, p: PublicKey): ByteArray {
        val alg = seq(oid(1, 2, 840, 113549, 1, 1, 11), byteArrayOf(0x05, 0x00)); val now = System.currentTimeMillis()
        val tbs = seq(der(0xa0, der(0x02, byteArrayOf(2))), der(0x02, byteArrayOf(1)), alg, name("DSP"), seq(utc(now - 86_400_000L), utc(now + 10L * 365 * 86_400_000L)), name("DSP"), p.encoded)
        val sig = Signature.getInstance("SHA256withRSA").run { initSign(k); update(tbs); sign() }
        return seq(tbs, alg, der(0x03, byteArrayOf(0) + sig)) }
    /** TLS: наш ключ и сертификат; сертификат сервера (самоподписанный adbd) принимается любой — соединение только на этом же устройстве. */
    fun ssl(): SSLContext {
        val km = object : X509ExtendedKeyManager() {
            override fun getClientAliases(t: String?, i: Array<out Principal>?) = arrayOf("adb")
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = "adb"
            override fun chooseEngineClientAlias(t: Array<out String>?, i: Array<out Principal>?, e: SSLEngine?) = "adb"
            override fun getServerAliases(t: String?, i: Array<out Principal>?): Array<String>? = null
            override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?): String? = null
            override fun getCertificateChain(a: String?) = arrayOf(cert())
            override fun getPrivateKey(a: String?) = priv }
        val tm = object : X509TrustManager { override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}; override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}; override fun getAcceptedIssuers() = arrayOf<X509Certificate>() }
        return SSLContext.getInstance("TLSv1.3").apply { init(arrayOf(km), arrayOf(tm), SecureRandom()) }
    }
    fun tls(s: Socket, host: String, port: Int): SSLSocket = (ssl().socketFactory.createSocket(s, host, port, true) as SSLSocket).apply { useClientMode = true; enabledProtocols = arrayOf("TLSv1.3"); startHandshake() }
}

/** Соединение с adbd: пакеты, вход (ключ, «Разрешить», TLS), потоки служб. */
class AdbConn private constructor(private var sock: Socket) {
    companion object {
        const val CNXN = 0x4e584e43; const val AUTH = 0x48545541; const val OPEN = 0x4e45504f; const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43; const val WRTE = 0x45545257; const val STLS = 0x534C5453
        const val VERSION = 0x01000001; const val MAXDATA = 256 * 1024
        const val AUTH_TOKEN = 1; const val AUTH_SIGNATURE = 2; const val AUTH_RSAPUBLICKEY = 3
        /** Подключиться и войти. waitAllowS — сколько ждать «Разрешить отладку?» на экране (первый раз без сопряжения). */
        fun connect(host: String, port: Int, keyName: String, waitAllowS: Int = 30, timeoutMs: Int = 4000): AdbConn {
            val s = Socket(); s.connect(InetSocketAddress(host, port), timeoutMs); s.tcpNoDelay = true; s.soTimeout = 10_000
            val c = AdbConn(s)
            try { c.handshake(host, port, keyName, waitAllowS) } catch (e: Throwable) { c.close(); throw e }
            s.soTimeout = 0; c.startReader(); return c }
    }
    class Msg(val cmd: Int, val a0: Int, val a1: Int, val data: ByteArray)
    private var ins: InputStream = BufferedInputStream(sock.getInputStream(), 65536); private var out: OutputStream = BufferedOutputStream(sock.getOutputStream(), 65536)
    @Volatile var banner = ""; @Volatile var closed = false; var maxData = 4096
    val features: Set<String> get() = banner.substringAfter("features=", "").substringBefore(';').split(',').filter { it.isNotEmpty() }.toSet()
    private val wlock = Any()
    fun send(cmd: Int, a0: Int, a1: Int, data: ByteArray = ByteArray(0)) = synchronized(wlock) {
        val h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        var sum = 0; for (b in data) sum += b.toInt() and 0xff
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(data.size).putInt(sum).putInt(cmd.inv())
        out.write(h.array()); out.write(data); out.flush() }
    private fun readFully(n: Int): ByteArray { val b = ByteArray(n); var o = 0; while (o < n) { val r = ins.read(b, o, n - o); if (r < 0) throw EOFException("adb закрыл соединение"); o += r }; return b }
    fun read(): Msg { val h = ByteBuffer.wrap(readFully(24)).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = h.int; val a0 = h.int; val a1 = h.int; val len = h.int; h.int; val magic = h.int
        if (magic != cmd.inv()) throw IOException("adb: испорченный пакет"); if (len < 0 || len > 16 * 1024 * 1024) throw IOException("adb: слишком большой пакет")
        return Msg(cmd, a0, a1, readFully(len)) }
    private fun handshake(host: String, port: Int, keyName: String, waitAllowS: Int) {
        send(CNXN, VERSION, MAXDATA, "host::features=shell_v2,cmd,stat_v2,ls_v2,fixed_push_mkdir,apex,abb,abb_exec".toByteArray())
        var sentKey = false; var sentSig = false; val until = System.currentTimeMillis() + 10_000L + waitAllowS * 1000L
        while (true) {
            val m = try { read() } catch (e: java.net.SocketTimeoutException) { if (sentKey && System.currentTimeMillis() < until) continue else throw IOException(if (sentKey) "не нажали «Разрешить» на экране" else "adb не отвечает") }
            when (m.cmd) {
                CNXN -> { banner = String(m.data).trimEnd('\u0000'); maxData = minOf(m.a1, MAXDATA).coerceAtLeast(4096); return }
                STLS -> { // отладка по Wi-Fi: дальше только TLS (ключ должен быть сопряжён)
                    send(STLS, 0x01000000, 0)
                    val t = AdbKey.tls(sock, host, port); sock = t; ins = BufferedInputStream(t.inputStream, 65536); out = BufferedOutputStream(t.outputStream, 65536) }
                AUTH -> if (m.a0 == AUTH_TOKEN) {
                    if (!sentSig) { sentSig = true; send(AUTH, AUTH_SIGNATURE, 0, AdbKey.signToken(m.data)) }
                    else if (!sentKey) { if (waitAllowS <= 0) throw IOException("adb не знает ключ DSP — нажми «Подключить» и разреши на экране")
                        sentKey = true; send(AUTH, AUTH_RSAPUBLICKEY, 0, (AdbKey.adbPublic(keyName) + "\u0000").toByteArray()); sock.soTimeout = 2000 } }
                else -> {}
            }
        }
    }
    // ---- потоки служб: OPEN → OKAY → WRTE/OKAY … → CLSE ----
    private val streams = java.util.concurrent.ConcurrentHashMap<Int, AdbStream>(); private var nextId = 1
    private fun startReader() { Thread({
        try { while (!closed) { val m = read(); val s = streams[m.a1]
            when (m.cmd) { OKAY -> s?.onOkay(m.a0); WRTE -> { if (s != null) { s.onData(m.data); send(OKAY, m.a1, m.a0) } else send(CLSE, 0, m.a0) }; CLSE -> { s?.onClose(); streams.remove(m.a1) } } } }
        catch (_: Throwable) {} finally { closed = true; for (s in streams.values) s.onClose(); streams.clear(); runCatching { sock.close() } } }, "adb-read").apply { isDaemon = true }.start() }
    @Synchronized fun open(service: String, waitMs: Long = 8000): AdbStream { if (closed) throw IOException("adb отключён")
        val id = nextId++; val s = AdbStream(this, id); streams[id] = s; send(OPEN, id, 0, (service + "\u0000").toByteArray())
        if (!s.awaitOpen(waitMs)) { streams.remove(id); throw IOException("adb не открыл «${service.substringBefore(':')}»") }
        return s }
    fun close() { closed = true; runCatching { sock.close() } }

    /** Поток службы: входящие данные — в очередь, исходящие — по одному пакету с ожиданием OKAY (так требует adb). */
    class AdbStream(private val c: AdbConn, val local: Int) : Chan {
        @Volatile var remote = 0; @Volatile var closed = false
        private val q = java.util.concurrent.LinkedBlockingQueue<ByteArray>(); private val okay = java.util.concurrent.Semaphore(0); private val opened = java.util.concurrent.CountDownLatch(1)
        fun onOkay(r: Int) { if (remote == 0) { remote = r; opened.countDown() } else okay.release() }
        fun onData(b: ByteArray) { q.put(b) }
        fun onClose() { closed = true; opened.countDown(); okay.release(); q.put(ByteArray(0)) }
        fun awaitOpen(ms: Long) = opened.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS) && remote != 0 && !closed
        /** Следующий кусок данных; пустой — поток закрыт. */
        override fun take(): ByteArray = if (closed && q.isEmpty()) ByteArray(0) else q.take()
        override fun write(b: ByteArray) { var o = 0; while (o < b.size && !closed) { val n = minOf(c.maxData, b.size - o); c.send(WRTE, local, remote, b.copyOfRange(o, o + n)); o += n
            if (!okay.tryAcquire(15, java.util.concurrent.TimeUnit.SECONDS)) throw IOException("adb не принял данные") } }
        override fun close() { if (!closed) { closed = true; runCatching { c.send(CLSE, local, remote) }; q.put(ByteArray(0)) } }
    }
}

/** Канал процесса: поток adb или соединение со своей службой оболочки ([ShellServer]). take() пустой — канал закрыт. */
interface Chan { fun take(): ByteArray; fun write(b: ByteArray); fun close() }
/** Канал поверх TCP (служба DSP на 127.0.0.1). */
class SockChan(private val s: Socket) : Chan {
    private val ins = s.getInputStream(); private val out = s.getOutputStream()
    override fun take(): ByteArray { val b = ByteArray(65536); val n = try { ins.read(b) } catch (e: IOException) { -1 }; return if (n <= 0) ByteArray(0) else b.copyOf(n) }
    override fun write(b: ByteArray) = synchronized(this) { out.write(b); out.flush() }
    override fun close() { runCatching { s.close() } }
}

/** Процесс через adb (shell v2): stdout, stderr и stdin раздельно — как у Process из Shizuku и su. */
class AdbProcess(private val st: Chan, private val v2: Boolean) : Process() {
    private val outP = PipedInputStream(1 shl 20); private val errP = PipedInputStream(1 shl 16)
    private val outW = PipedOutputStream(outP); private val errW = PipedOutputStream(errP)
    @Volatile private var code = -1; private val done = java.util.concurrent.CountDownLatch(1)
    init { Thread({
        try { if (!v2) { while (true) { val b = st.take(); if (b.isEmpty()) break; outW.write(b); outW.flush() } }
            else { val acc = ByteArrayOutputStream()
                loop@ while (true) { val b = st.take(); if (b.isEmpty()) break; acc.write(b); var a = acc.toByteArray(); var p = 0
                    while (a.size - p >= 5) { val id = a[p].toInt() and 0xff; val len = ByteBuffer.wrap(a, p + 1, 4).order(ByteOrder.LITTLE_ENDIAN).int; if (a.size - p - 5 < len) break
                        val d = a.copyOfRange(p + 5, p + 5 + len); p += 5 + len
                        when (id) { 1 -> { outW.write(d); outW.flush() }; 2 -> { errW.write(d); errW.flush() }; 3 -> { code = if (d.isNotEmpty()) d[0].toInt() and 0xff else 0; break@loop } } }
                    acc.reset(); acc.write(a, p, a.size - p) } } }
        catch (_: Throwable) {} finally { runCatching { outW.close() }; runCatching { errW.close() }; if (code < 0) code = 0; done.countDown(); st.close() } }, "adb-proc").apply { isDaemon = true }.start() }
    private val stdin = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))
        override fun write(b: ByteArray, off: Int, len: Int) { val d = b.copyOfRange(off, off + len)
            st.write(if (v2) ByteBuffer.allocate(5 + len).order(ByteOrder.LITTLE_ENDIAN).put(0).putInt(len).put(d).array() else d) }
        override fun close() { if (v2) runCatching { st.write(byteArrayOf(4, 0, 0, 0, 0)) } } }
    override fun getOutputStream(): OutputStream = stdin
    override fun getInputStream(): InputStream = outP
    override fun getErrorStream(): InputStream = errP
    override fun waitFor(): Int { done.await(); return code }
    override fun exitValue(): Int { if (done.count > 0) throw IllegalThreadStateException("ещё работает"); return code }
    override fun destroy() { st.close() }
}
