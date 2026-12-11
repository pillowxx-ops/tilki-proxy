package com.pillowxx.tilkiproxy

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class ProxySunucuTest {
    private lateinit var proxy: ProxySunucu
    private var proxyPort = 0
    private val kapatilacak = mutableListOf<ServerSocket>()

    @Before
    fun kur() {
        proxyPort = ServerSocket(0).use { it.localPort }
        // Testlerdeki hedef sunucular 127.0.0.1'de olduğu için filtre burada kapalı
        proxy = ProxySunucu(proxyPort) { true }
        proxy.baslat()
    }

    @After
    fun topla() {
        proxy.durdur()
        kapatilacak.forEach { it.close() }
    }

    private fun baglan() = Socket().apply {
        connect(InetSocketAddress("127.0.0.1", proxyPort), 5000)
        soTimeout = 5000
    }

    /** Gelen her şeyi geri yollayan sunucu. */
    private fun yankiSunucu(): Int {
        val s = ServerSocket(0)
        kapatilacak += s
        thread(isDaemon = true) {
            while (true) {
                val c = try { s.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) {
                    c.use { runCatching { it.getInputStream().copyTo(it.getOutputStream()) } }
                }
            }
        }
        return s.localPort
    }

    private fun satirOku(d: DataInputStream): String {
        val sb = StringBuilder()
        while (true) {
            val b = d.read()
            if (b < 0 || b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    @Test
    fun httpConnectTuneli() {
        val hedef = yankiSunucu()
        baglan().use { c ->
            val cikis = c.getOutputStream()
            val giris = DataInputStream(c.getInputStream())
            cikis.write("CONNECT 127.0.0.1:$hedef HTTP/1.1\r\nHost: 127.0.0.1:$hedef\r\n\r\n".toByteArray())
            assertEquals("HTTP/1.1 200 Connection established", satirOku(giris))
            assertEquals("", satirOku(giris))
            val veri = ByteArray(200_000) { (it % 251).toByte() }
            thread { cikis.write(veri); cikis.flush() }
            val gelen = ByteArray(veri.size)
            giris.readFully(gelen)
            assertTrue(veri.contentEquals(gelen))
        }
    }

    @Test
    fun socks5AlanAdiyla() {
        val hedef = yankiSunucu()
        baglan().use { c ->
            val cikis = c.getOutputStream()
            val giris = DataInputStream(c.getInputStream())
            cikis.write(byteArrayOf(5, 1, 0))
            assertEquals(5, giris.read()); assertEquals(0, giris.read())
            val ad = "localhost".toByteArray()
            cikis.write(byteArrayOf(5, 1, 0, 3, ad.size.toByte()) + ad + byteArrayOf((hedef shr 8).toByte(), hedef.toByte()))
            val yanit = ByteArray(10); giris.readFully(yanit)
            assertEquals(0, yanit[1].toInt())
            cikis.write("merhaba tilki".toByteArray())
            val gelen = ByteArray(13); giris.readFully(gelen)
            assertEquals("merhaba tilki", String(gelen))
        }
    }

    @Test
    fun socks5UlasilamayanHedef() {
        val bosPort = ServerSocket(0).use { it.localPort }
        baglan().use { c ->
            val cikis = c.getOutputStream()
            val giris = DataInputStream(c.getInputStream())
            cikis.write(byteArrayOf(5, 1, 0))
            giris.readFully(ByteArray(2))
            cikis.write(byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1, (bosPort shr 8).toByte(), bosPort.toByte()))
            val yanit = ByteArray(10); giris.readFully(yanit)
            assertEquals(5, yanit[1].toInt())
        }
    }

    @Test
    fun duzHttpIstegi() {
        val s = ServerSocket(0)
        kapatilacak += s
        var gelenBaslik = ""
        thread(isDaemon = true) {
            s.accept().use { c ->
                val d = DataInputStream(c.getInputStream())
                val sb = StringBuilder()
                while (true) {
                    val satir = satirOku(d)
                    if (satir.isEmpty()) break
                    sb.append(satir).append('\n')
                }
                gelenBaslik = sb.toString()
                c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".toByteArray())
            }
        }
        baglan().use { c ->
            c.getOutputStream().write(
                ("GET http://127.0.0.1:${s.localPort}/yol?x=1 HTTP/1.1\r\nHost: 127.0.0.1:${s.localPort}\r\n" +
                    "Proxy-Connection: keep-alive\r\nUser-Agent: test\r\n\r\n").toByteArray()
            )
            val yanit = c.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(yanit.startsWith("HTTP/1.1 200 OK"))
            assertTrue(yanit.endsWith("ok"))
        }
        assertTrue(gelenBaslik.startsWith("GET /yol?x=1 HTTP/1.1\n"))
        assertTrue(gelenBaslik.contains("User-Agent: test"))
        assertTrue(gelenBaslik.contains("Connection: close"))
        assertFalse(gelenBaslik.contains("Proxy-Connection"))
    }

    /** Filtresi açık (uygulamadaki gibi) bir proxy'ye geçer. */
    private fun filtreliProxy() {
        proxy.durdur()
        proxyPort = ServerSocket(0).use { it.localPort }
        proxy = ProxySunucu(proxyPort)
        proxy.baslat()
    }

    @Test
    fun telefonunKendisineHttpReddedilir() {
        val hedef = yankiSunucu()
        filtreliProxy()
        for (istek in listOf(
            "CONNECT 127.0.0.1:$hedef HTTP/1.1",
            "CONNECT localhost:$hedef HTTP/1.1",
            "CONNECT 0.0.0.0:$hedef HTTP/1.1",
            "CONNECT [::1]:$hedef HTTP/1.1",
            "GET http://127.0.0.1:$hedef/ HTTP/1.1",
        )) {
            baglan().use { c ->
                c.getOutputStream().write("$istek\r\n\r\n".toByteArray())
                val yanit = c.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
                assertTrue(istek, yanit.startsWith("HTTP/1.1 403"))
            }
        }
    }

    @Test
    fun telefonunKendisineSocksReddedilir() {
        val hedef = yankiSunucu()
        filtreliProxy()
        baglan().use { c ->
            val cikis = c.getOutputStream()
            val giris = DataInputStream(c.getInputStream())
            cikis.write(byteArrayOf(5, 1, 0))
            giris.readFully(ByteArray(2))
            cikis.write(byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1, (hedef shr 8).toByte(), hedef.toByte()))
            val yanit = ByteArray(10); giris.readFully(yanit)
            assertEquals(2, yanit[1].toInt())
        }
    }

    @Test
    fun disAdreslerEngellenmez() {
        // 203.0.113.0/24 belgeleme için ayrılmıştır; hiçbir arayüzde bulunmaz
        assertFalse(telefonunKendisi(InetAddress.getByName("203.0.113.7")))
        assertTrue(telefonunKendisi(InetAddress.getByName("127.0.0.1")))
    }

    @Test
    fun bozukIstek() {
        baglan().use { c ->
            c.getOutputStream().write("SACMA\r\n\r\n".toByteArray())
            val yanit = c.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            assertTrue(yanit.startsWith("HTTP/1.1 400"))
        }
    }
}
