package app.carsound

import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Соединения онлайн-плеера (YouTube Music, звук, обложки). Там, где провайдер замедляет YouTube по имени сайта в начале
 * защищённого соединения (TLS ClientHello), это начало отправляется разрезанным: две TLS-записи и два TCP-пакета, имя сайта —
 * на стыке. Сервер собирает их как обычно (так разрешает стандарт TLS), а фильтр по одному пакету имени не видит.
 * Только для адресов YouTube/Google; шифрование и проверка сертификата — как обычно (тот же системный TLS).
 * Режим: авто (включается сам в стране, где YouTube замедляют, или после обрывов связи с YouTube), всегда вкл., выкл.
 */
object YtNet {
    /** 0 — авто, 1 — всегда, 2 — выключено. */
    @Volatile var mode = 0
    /** Авто решило: нужно (страна или обрывы). */
    @Volatile var auto = false
    /** Страны, где YouTube замедляют, — сразу с обходом. */
    val SLOW = setOf("RU")
    var onAuto: (() -> Unit)? = null
    /** Сколько соединений ушло с разрезанным началом (видно в настройках). */
    @Volatile var splits = 0
    fun on() = mode == 1 || (mode == 0 && auto)
    fun isYt(host: String) = host.endsWith("youtube.com") || host.endsWith("googlevideo.com") || host.endsWith("ytimg.com") ||
        host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com") || host.endsWith("googleapis.com") || host.endsWith("youtube-nocookie.com")
    /** Открыть соединение (с обходом, если он нужен и это адрес YouTube). */
    fun open(u: URL): HttpURLConnection {
        val c = u.openConnection() as HttpURLConnection
        if (on() && c is HttpsURLConnection && isYt(u.host)) c.sslSocketFactory = factory
        return c
    }
    /** Связь с YouTube оборвалась/не открылась (таймаут, сброс) — в «авто» дальше с обходом. */
    fun failed(e: Throwable) {
        if (mode != 0 || auto) return
        if (e is java.net.SocketTimeoutException || e is java.net.ConnectException || e is javax.net.ssl.SSLException || e.message?.contains("reset", true) == true) {
            auto = true; onAuto?.invoke() }
    }
    val factory: SSLSocketFactory by lazy { Frag(SSLSocketFactory.getDefault() as SSLSocketFactory) }

    /** Разрезать первую TLS-запись (ClientHello) на две записи по середине имени сайта. Иначе — как есть (null). */
    fun split(b: ByteArray, off: Int, len: Int): Pair<ByteArray, ByteArray>? {
        if (len < 50 || b[off].toInt() != 0x16 || b[off + 1].toInt() != 3) return null
        val recLen = ((b[off + 3].toInt() and 0xff) shl 8) or (b[off + 4].toInt() and 0xff)
        if (recLen + 5 != len) return null   // запись пришла не целиком одной записью — не трогаем
        val sni = findSni(b, off + 5, recLen) ?: (off + 5 + recLen / 2)
        val cut = (sni - (off + 5)).coerceIn(1, recLen - 1)   // байты полезной нагрузки до разреза
        val r1 = ByteArray(5 + cut); val r2 = ByteArray(5 + recLen - cut)
        r1[0] = 0x16; r1[1] = b[off + 1]; r1[2] = b[off + 2]; r1[3] = (cut shr 8).toByte(); r1[4] = cut.toByte()
        System.arraycopy(b, off + 5, r1, 5, cut)
        val rest = recLen - cut
        r2[0] = 0x16; r2[1] = b[off + 1]; r2[2] = b[off + 2]; r2[3] = (rest shr 8).toByte(); r2[4] = rest.toByte()
        System.arraycopy(b, off + 5 + cut, r2, 5, rest)
        return r1 to r2
    }
    /** Середина имени сайта в расширении server_name ClientHello (абсолютный индекс в b) или null. */
    fun findSni(b: ByteArray, p0: Int, n: Int): Int? = runCatching {
        var p = p0; val end = p0 + n
        if (b[p].toInt() != 1) return null           // handshake: client_hello
        p += 4                                       // тип + длина
        p += 2 + 32                                  // версия + random
        p += 1 + (b[p].toInt() and 0xff)             // session id
        p += 2 + (((b[p].toInt() and 0xff) shl 8) or (b[p + 1].toInt() and 0xff))   // шифры
        p += 1 + (b[p].toInt() and 0xff)             // сжатие
        val extEnd = p + 2 + (((b[p].toInt() and 0xff) shl 8) or (b[p + 1].toInt() and 0xff)); p += 2
        while (p + 4 <= minOf(extEnd, end)) {
            val t = ((b[p].toInt() and 0xff) shl 8) or (b[p + 1].toInt() and 0xff); val l = ((b[p + 2].toInt() and 0xff) shl 8) or (b[p + 3].toInt() and 0xff)
            if (t == 0) {   // server_name: список(2) тип(1) длина(2) имя
                val nameLen = ((b[p + 7].toInt() and 0xff) shl 8) or (b[p + 8].toInt() and 0xff); val name = p + 9
                return name + maxOf(1, nameLen / 2)
            }
            p += 4 + l
        }
        null
    }.getOrNull()

    /** Поток, у которого первая запись (ClientHello) уходит двумя TLS-записями и двумя TCP-пакетами. */
    private class FragOut(private val o: OutputStream, private val sock: Socket) : OutputStream() {
        private var first = true
        override fun write(b: Int) { first = false; o.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (first) { first = false
                val sp = split(b, off, len)
                if (sp != null) { splits++; runCatching { sock.tcpNoDelay = true }; o.write(sp.first); o.flush(); Thread.sleep(3); o.write(sp.second); o.flush(); return } }
            o.write(b, off, len)
        }
        override fun flush() = o.flush()
        override fun close() = o.close()
    }
    /** Обычный сокет, только поток записи — FragOut. TLS поверх него — системный (проверка сертификата как обычно). */
    private class FragSock(private val s: Socket) : Socket() {
        private val out by lazy { FragOut(s.getOutputStream(), s) }
        override fun getOutputStream(): OutputStream = out
        override fun getInputStream() = s.getInputStream()
        override fun connect(a: java.net.SocketAddress?) = s.connect(a)
        override fun connect(a: java.net.SocketAddress?, t: Int) = s.connect(a, t)
        override fun bind(a: java.net.SocketAddress?) = s.bind(a)
        override fun getInetAddress(): InetAddress? = s.inetAddress
        override fun getLocalAddress(): InetAddress? = s.localAddress
        override fun getPort() = s.port
        override fun getLocalPort() = s.localPort
        override fun getRemoteSocketAddress() = s.remoteSocketAddress
        override fun getLocalSocketAddress() = s.localSocketAddress
        override fun setTcpNoDelay(on: Boolean) { s.tcpNoDelay = on }
        override fun getTcpNoDelay() = s.tcpNoDelay
        override fun setSoLinger(on: Boolean, l: Int) = s.setSoLinger(on, l)
        override fun getSoLinger() = s.soLinger
        override fun setSoTimeout(t: Int) { s.soTimeout = t }
        override fun getSoTimeout() = s.soTimeout
        override fun setSendBufferSize(n: Int) { s.sendBufferSize = n }
        override fun getSendBufferSize() = s.sendBufferSize
        override fun setReceiveBufferSize(n: Int) { s.receiveBufferSize = n }
        override fun getReceiveBufferSize() = s.receiveBufferSize
        override fun setKeepAlive(on: Boolean) { s.keepAlive = on }
        override fun getKeepAlive() = s.keepAlive
        override fun close() = s.close()
        override fun shutdownInput() = s.shutdownInput()
        override fun shutdownOutput() = s.shutdownOutput()
        override fun isConnected() = s.isConnected
        override fun isBound() = s.isBound
        override fun isClosed() = s.isClosed
        override fun isInputShutdown() = s.isInputShutdown
        override fun isOutputShutdown() = s.isOutputShutdown
        override fun toString() = "Frag[$s]"
    }
    private class Frag(private val base: SSLSocketFactory) : SSLSocketFactory() {
        override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites
        override fun createSocket(s: Socket, host: String?, port: Int, autoClose: Boolean): Socket = base.createSocket(FragSock(s), host, port, autoClose)
        override fun createSocket(host: String, port: Int): Socket = createSocket(Socket(host, port), host, port, true)
        override fun createSocket(host: String, port: Int, la: InetAddress?, lp: Int): Socket = createSocket(Socket(host, port, la, lp), host, port, true)
        override fun createSocket(a: InetAddress, port: Int): Socket = createSocket(Socket(a, port), a.hostName, port, true)
        override fun createSocket(a: InetAddress, port: Int, la: InetAddress?, lp: Int): Socket = createSocket(Socket(a, port, la, lp), a.hostName, port, true)
        // без адреса (так соединяется Java на компьютере без прокси) — как есть; Android (HttpsURLConnection на OkHttp) всегда
        // подключает обычный сокет сам и зовёт createSocket(сокет, …) — там и режется ClientHello
        override fun createSocket(): Socket = base.createSocket()
    }
}
