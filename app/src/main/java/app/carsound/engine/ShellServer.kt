package app.carsound

import java.io.*
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Своя служба оболочки — как сервер Shizuku. Встроенный ADB запускает её ОДИН раз (app_process с правами оболочки, отдельная
 * сессия — setsid), дальше она живёт сама: без adb, без Wi‑Fi, пока магнитола не перезагрузится. Приложение говорит с ней по
 * 127.0.0.1:порт с секретным ключом (порт и ключ знает только приложение — оно их и выдало при запуске).
 *
 * Запрос: ключ (UTF), операция (UTF): «ping» → «pong <версия>»; «quit» → выход; «exec» + команда (UTF) → процесс `sh -c`,
 * дальше кадры как в adb shell v2 (1 байт id + 4 байта длины LE + данные): 1 — stdout, 2 — stderr, 3 — код выхода;
 * от приложения: 0 — stdin, 4 — закрыть stdin. Приложение закрыло соединение — процесс завершается (как CLSE в adb).
 */
object ShellServer {
    /** Запуск в отдельной сессии (setsid есть в toybox с Android 7, иначе nohup), в фон, вывод — в никуда: adb закроется — служба останется. */
    fun launcher(run: String) = "if command -v setsid >/dev/null 2>&1; then setsid sh -c \"$run\" </dev/null >/dev/null 2>&1 & else nohup sh -c \"$run\" </dev/null >/dev/null 2>&1 & fi; sleep 0.3; echo started"
    @JvmStatic fun main(a: Array<String>) {
        val port = a[0].toInt(); val token = a[1]; val ver = a.getOrNull(2) ?: "?"
        val ss = try { ServerSocket(port, 16, InetAddress.getByName("127.0.0.1")) } catch (e: Throwable) { System.err.println("BIND ${e.message}"); System.exit(2); return }
        println("SERVER ok"); System.out.flush()
        while (true) { val s = try { ss.accept() } catch (e: Throwable) { Thread.sleep(200); continue }   // сбой приёма — не крутить процессор
            Thread({ try { serve(s, token, ver) } catch (_: Throwable) {} finally { runCatching { s.close() } } }, "dsp-shell").apply { isDaemon = true }.start() }
    }
    private fun serve(s: Socket, token: String, ver: String) {
        s.soTimeout = 5000; s.tcpNoDelay = true
        val din = DataInputStream(BufferedInputStream(s.getInputStream())); val dout = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 65536))
        val tok = din.readUTF()
        if (!java.security.MessageDigest.isEqual(tok.toByteArray(), token.toByteArray())) { Thread.sleep(300); return }   // чужой — молча закрыть
        when (din.readUTF()) {
            "ping" -> { dout.writeUTF("pong $ver"); dout.flush() }
            "quit" -> { dout.writeUTF("bye"); dout.flush(); System.exit(0) }
            "exec" -> { val cmd = din.readUTF(); s.soTimeout = 0; run(cmd, din, dout) }
            // запрос к системной службе от имени оболочки (как ShizukuBinderWrapper): данные и ответ — байты Parcel
            "binder" -> { val name = din.readUTF(); val code = din.readInt(); val flags = din.readInt(); val n = din.readInt()
                if (n !in 0..(1 shl 20)) return
                val data = ByteArray(n); din.readFully(data)
                val r = runCatching { binder(name, code, flags, data) }
                r.onSuccess { dout.writeBoolean(true); dout.writeInt(it.size); dout.write(it) }.onFailure { dout.writeBoolean(false); dout.writeUTF(it.toString().take(300)) }
                dout.flush() }
        }
    }
    private fun binder(name: String, code: Int, flags: Int, data: ByteArray): ByteArray {
        val b = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name) as android.os.IBinder?
            ?: throw IllegalStateException("нет службы $name")
        val oneway = flags and android.os.IBinder.FLAG_ONEWAY != 0
        val d = android.os.Parcel.obtain(); val r = android.os.Parcel.obtain()
        try { d.unmarshall(data, 0, data.size); d.setDataPosition(0); b.transact(code, d, if (oneway) null else r, flags); return if (oneway) ByteArray(0) else r.marshall() }
        finally { d.recycle(); r.recycle() }
    }
    private fun run(cmd: String, din: DataInputStream, dout: DataOutputStream) {
        val p = ProcessBuilder("sh", "-c", cmd).start(); val lock = Any()
        fun frame(id: Int, b: ByteArray, n: Int) = synchronized(lock) { dout.write(id); dout.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()); dout.write(b, 0, n); dout.flush() }
        fun pump(ins: InputStream, id: Int) = Thread { try { val b = ByteArray(65536); while (true) { val n = ins.read(b); if (n < 0) break; frame(id, b, n) } } catch (_: Throwable) {} }.apply { isDaemon = true; start() }
        val o = pump(p.inputStream, 1); val e = pump(p.errorStream, 2)
        // от приложения: stdin; соединение закрыто — процесс остановить (как закрытие потока в adb)
        Thread { try { val pin = p.outputStream
            while (true) { val id = din.read(); if (id < 0) break; val hb = ByteArray(4); din.readFully(hb); val n = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN).int
                val d = ByteArray(n); din.readFully(d); if (id == 0) { pin.write(d); pin.flush() } else if (id == 4) runCatching { pin.close() } }
        } catch (_: Throwable) {} finally { if (p.isAlive) { p.destroy(); Thread.sleep(300); if (p.isAlive) p.destroyForcibly() } } }.apply { isDaemon = true; start() }
        val code = p.waitFor(); o.join(2000); e.join(2000)
        runCatching { frame(3, byteArrayOf(code.toByte()), 1) }
    }
}
