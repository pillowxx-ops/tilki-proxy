package com.pillowxx.tilkiproxy

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Servis ile ekranın paylaştığı canlı durum. */
object Durum {
    @Volatile var calisiyor = false
    @Volatile var port = 8080
    @Volatile var hata: String? = null
    val acikBaglanti = AtomicInteger(0)
    val toplamBaglanti = AtomicLong(0)
    val gonderilen = AtomicLong(0) // bilgisayar -> internet
    val alinan = AtomicLong(0)     // internet -> bilgisayar
    val reddedilen = AtomicLong(0)
    @Volatile var sonReddedilen: String? = null

    fun sifirla() {
        acikBaglanti.set(0); toplamBaglanti.set(0)
        gonderilen.set(0); alinan.set(0); reddedilen.set(0)
        sonReddedilen = null
    }
}

object Ag {
    data class Adres(val ip: String, val tur: String)

    private val hucreselOnekler =
        listOf("rmnet", "ccmni", "pdp", "v4-", "clat", "wwan", "seth", "radio", "tun", "ppp")

    /** Mobil veri ya da VPN arayüzü mü? Bunlardan gelen bağlantılar kabul edilmez. */
    fun disArayuz(ad: String): Boolean {
        val a = ad.lowercase()
        return hucreselOnekler.any { a.startsWith(it) }
    }

    /** Bilgisayarın bağlanabileceği yerel adresler (hotspot, Wi-Fi, USB). */
    fun yerelAdresler(): List<Adres> {
        val liste = mutableListOf<Adres>()
        try {
            val arayuzler = NetworkInterface.getNetworkInterfaces() ?: return liste
            for (ni in arayuzler) {
                if (!ni.isUp || ni.isLoopback || disArayuz(ni.name)) continue
                val ad = ni.name.lowercase()
                val tur = when {
                    ad.startsWith("rndis") || ad.startsWith("usb") || ad.startsWith("ncm") -> "USB"
                    ad.startsWith("bt") -> "Bluetooth"
                    else -> "Wi-Fi"
                }
                for (a in ni.inetAddresses) {
                    if (a is Inet4Address && a.isSiteLocalAddress) {
                        liste += Adres(a.hostAddress ?: continue, tur)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return liste
    }
}

/**
 * Hedef telefonun kendisi mi (127.0.0.1, 0.0.0.0 ya da kendi ağ adreslerinden biri)?
 * İstemciler proxy üzerinden telefonun yerel servislerine ulaşamasın diye reddedilir.
 */
fun telefonunKendisi(ip: InetAddress): Boolean {
    if (ip.isLoopbackAddress || ip.isAnyLocalAddress) return true
    return try {
        NetworkInterface.getByInetAddress(ip) != null
    } catch (_: Exception) {
        false
    }
}

/**
 * Tek portta hem HTTP(S) hem SOCKS5 proxy. İlk bayt 0x05 ise SOCKS5,
 * değilse HTTP olarak ele alınır.
 */
class ProxySunucu(
    private val port: Int,
    private val hedefIzinli: (InetAddress) -> Boolean = { !telefonunKendisi(it) },
) {
    private var dinleyici: ServerSocket? = null
    private val havuz = Executors.newCachedThreadPool()
    private val zamanlayici = Executors.newSingleThreadScheduledExecutor()
    private val aciklar = ConcurrentHashMap.newKeySet<Socket>()

    fun baslat() {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress(port), 128)
        dinleyici = s
        havuz.execute { kabulDongusu(s) }
    }

    fun durdur() {
        kapat(dinleyici)
        dinleyici = null
        for (s in aciklar) kapat(s)
        aciklar.clear()
        havuz.shutdownNow()
        zamanlayici.shutdownNow()
    }

    private fun kabulDongusu(s: ServerSocket) {
        while (!s.isClosed) {
            val istemci = try {
                s.accept()
            } catch (_: IOException) {
                break
            }
            if (!izinli(istemci)) {
                Durum.reddedilen.incrementAndGet()
                Durum.sonReddedilen = tanim(istemci)
                kapat(istemci)
                continue
            }
            aciklar += istemci
            try {
                havuz.execute { istemciyiIsle(istemci) }
            } catch (_: Exception) {
                kapat(istemci)
            }
        }
    }

    /** Yalnızca yerel ağdan (hotspot/Wi-Fi/USB) gelen istemciler kabul edilir. */
    private fun izinli(istemci: Socket): Boolean {
        val uzak = istemci.inetAddress ?: return false
        val yerelAdres = uzak.isLoopbackAddress || uzak.isSiteLocalAddress || uzak.isLinkLocalAddress ||
            (uzak is Inet6Address && (uzak.address[0].toInt() and 0xfe) == 0xfc)
        if (!yerelAdres) return false
        return try {
            val ni = NetworkInterface.getByInetAddress(istemci.localAddress)
            ni == null || !Ag.disArayuz(ni.name)
        } catch (_: Exception) {
            true
        }
    }

    /** Reddedilen istemcinin adresi ve bağlandığı arayüz (ekranda gösterilir). */
    private fun tanim(istemci: Socket): String {
        val arayuz = try {
            NetworkInterface.getByInetAddress(istemci.localAddress)?.name
        } catch (_: Exception) {
            null
        }
        return "${istemci.inetAddress?.hostAddress} (${arayuz ?: "?"})"
    }

    private fun istemciyiIsle(istemci: Socket) {
        try {
            istemci.tcpNoDelay = true
            istemci.keepAlive = true
            istemci.soTimeout = 30_000
            val giris = BufferedInputStream(istemci.getInputStream(), 16 * 1024)
            giris.mark(1)
            val ilk = giris.read()
            if (ilk < 0) return
            giris.reset()
            if (ilk == 5) socks5(istemci, giris) else http(istemci, giris)
        } catch (_: Exception) {
        } finally {
            kapat(istemci)
        }
    }

    // ---------------------------------------------------------------- HTTP

    private fun http(istemci: Socket, giris: BufferedInputStream) {
        val cikis = istemci.getOutputStream()
        val baslik = basligiOku(giris) ?: return
        val satirlar = baslik.split("\r\n")
        val parca = satirlar[0].split(' ')
        if (parca.size < 3) return httpHata(cikis, "400 Bad Request")
        val yontem = parca[0]
        val hedefMetin = parca[1]
        val surum = parca[2]

        if (yontem.equals("CONNECT", ignoreCase = true)) {
            val hp = hostPort(hedefMetin, 443) ?: return httpHata(cikis, "400 Bad Request")
            val adres = InetSocketAddress(hp.first, hp.second)
            if (yasak(adres)) return httpHata(cikis, "403 Forbidden")
            val hedef = baglan(adres) ?: return httpHata(cikis, "502 Bad Gateway")
            cikis.write("HTTP/1.1 200 Connection established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            cikis.flush()
            aktar(istemci, giris, hedef)
            return
        }

        if (!hedefMetin.startsWith("http://", ignoreCase = true)) {
            return httpHata(cikis, "400 Bad Request")
        }
        val kalan = hedefMetin.substring(7)
        val bolme = kalan.indexOfFirst { it == '/' || it == '?' }
        val yetki = (if (bolme < 0) kalan else kalan.substring(0, bolme)).substringAfterLast('@')
        val yol = when {
            bolme < 0 -> "/"
            kalan[bolme] == '?' -> "/" + kalan.substring(bolme)
            else -> kalan.substring(bolme)
        }
        val hp = hostPort(yetki, 80) ?: return httpHata(cikis, "400 Bad Request")
        val adres = InetSocketAddress(hp.first, hp.second)
        if (yasak(adres)) return httpHata(cikis, "403 Forbidden")
        val hedef = baglan(adres) ?: return httpHata(cikis, "502 Bad Gateway")

        val basliklar = satirlar.drop(1).filter { it.isNotEmpty() }
        val yukseltme = basliklar.any { it.substringBefore(':').trim().equals("upgrade", true) }
        val sb = StringBuilder()
        sb.append(yontem).append(' ').append(yol).append(' ').append(surum).append("\r\n")
        for (s in basliklar) {
            val ad = s.substringBefore(':').trim().lowercase()
            if (ad == "proxy-connection" || ad == "proxy-authorization") continue
            if (!yukseltme && (ad == "connection" || ad == "keep-alive")) continue
            sb.append(s).append("\r\n")
        }
        // Her bağlantıda tek istek: sunucu yanıtı bitirince bağlantıyı kapatır.
        if (!yukseltme) sb.append("Connection: close\r\n")
        sb.append("\r\n")
        try {
            hedef.getOutputStream().write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        } catch (e: IOException) {
            kapat(hedef)
            return httpHata(cikis, "502 Bad Gateway")
        }
        aktar(istemci, giris, hedef)
    }

    /** İstek başlığını boş satıra kadar okur; bağlantı erken kapanırsa null. */
    private fun basligiOku(giris: InputStream): String? {
        val sb = StringBuilder(512)
        var durum = 0
        while (sb.length < 64 * 1024) {
            val b = giris.read()
            if (b < 0) return null
            sb.append(b.toChar())
            durum = when {
                b == '\r'.code && (durum == 0 || durum == 2) -> durum + 1
                b == '\n'.code && (durum == 1 || durum == 3) -> durum + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (durum == 4) return sb.toString()
        }
        return null
    }

    private fun httpHata(cikis: OutputStream, durum: String) {
        try {
            cikis.write("HTTP/1.1 $durum\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            cikis.flush()
        } catch (_: IOException) {
        }
    }

    private fun hostPort(metin: String, varsayilan: Int): Pair<String, Int>? {
        val host: String
        val portMetin: String?
        if (metin.startsWith("[")) {
            val son = metin.indexOf(']')
            if (son < 0) return null
            host = metin.substring(1, son)
            portMetin = if (son + 1 < metin.length && metin[son + 1] == ':') metin.substring(son + 2) else null
        } else {
            val i = metin.lastIndexOf(':')
            host = if (i < 0) metin else metin.substring(0, i)
            portMetin = if (i < 0) null else metin.substring(i + 1)
        }
        if (host.isEmpty()) return null
        val port = if (portMetin == null) varsayilan else portMetin.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return host to port
    }

    // -------------------------------------------------------------- SOCKS5

    private fun socks5(istemci: Socket, giris: BufferedInputStream) {
        val d = DataInputStream(giris)
        val cikis = istemci.getOutputStream()

        d.readUnsignedByte() // sürüm
        val yontemler = ByteArray(d.readUnsignedByte())
        d.readFully(yontemler)
        if (0.toByte() !in yontemler) {
            cikis.write(byteArrayOf(5, 0xFF.toByte())); cikis.flush()
            return
        }
        cikis.write(byteArrayOf(5, 0)); cikis.flush()

        if (d.readUnsignedByte() != 5) return
        val komut = d.readUnsignedByte()
        d.readUnsignedByte() // ayrılmış
        val adres: InetSocketAddress = when (d.readUnsignedByte()) {
            1 -> {
                val b = ByteArray(4); d.readFully(b)
                InetSocketAddress(InetAddress.getByAddress(b), d.readUnsignedShort())
            }
            3 -> {
                val b = ByteArray(d.readUnsignedByte()); d.readFully(b)
                val ad = String(b, Charsets.ISO_8859_1)
                val port = d.readUnsignedShort()
                InetSocketAddress(ad, port) // DNS telefonda çözülür
            }
            4 -> {
                val b = ByteArray(16); d.readFully(b)
                InetSocketAddress(InetAddress.getByAddress(b), d.readUnsignedShort())
            }
            else -> return socksYanit(cikis, 8) // adres türü desteklenmiyor
        }
        if (komut != 1) return socksYanit(cikis, 7) // yalnızca CONNECT
        if (adres.port == 0) return socksYanit(cikis, 1)
        if (yasak(adres)) return socksYanit(cikis, 2) // kurallar izin vermiyor
        val hedef = baglan(adres) ?: return socksYanit(cikis, if (adres.isUnresolved) 4 else 5)
        socksYanit(cikis, 0)
        aktar(istemci, giris, hedef)
    }

    private fun socksYanit(cikis: OutputStream, kod: Int) {
        try {
            cikis.write(byteArrayOf(5, kod.toByte(), 0, 1, 0, 0, 0, 0, 0, 0))
            cikis.flush()
        } catch (_: IOException) {
        }
    }

    // --------------------------------------------------------------- Ortak

    /** Çözülemeyen adresler burada değil, bağlanırken hata verir. */
    private fun yasak(adres: InetSocketAddress): Boolean {
        val ip = adres.address ?: return false
        return !hedefIzinli(ip)
    }

    private fun baglan(adres: InetSocketAddress): Socket? {
        if (adres.isUnresolved) return null
        val s = Socket()
        return try {
            s.tcpNoDelay = true
            s.keepAlive = true
            s.connect(adres, 15_000)
            aciklar += s
            s
        } catch (_: Exception) {
            kapat(s)
            null
        }
    }

    /** İki yönlü veri aktarımı; bir taraf bitince diğerine kısa bir süre tanınır. */
    private fun aktar(istemci: Socket, istemciGiris: InputStream, hedef: Socket) {
        Durum.toplamBaglanti.incrementAndGet()
        Durum.acikBaglanti.incrementAndGet()
        val ilkBiten = AtomicBoolean(false)
        val birYonBitti = {
            if (ilkBiten.compareAndSet(false, true)) {
                try {
                    zamanlayici.schedule({ kapat(istemci); kapat(hedef) }, 15, TimeUnit.SECONDS)
                } catch (_: Exception) {
                    kapat(istemci); kapat(hedef)
                }
            }
        }
        try {
            istemci.soTimeout = 0
            val donus = havuz.submit {
                kopyala(hedef.getInputStream(), istemci.getOutputStream(), Durum.alinan)
                try { istemci.shutdownOutput() } catch (_: Exception) {}
                birYonBitti()
            }
            kopyala(istemciGiris, hedef.getOutputStream(), Durum.gonderilen)
            try { hedef.shutdownOutput() } catch (_: Exception) {}
            birYonBitti()
            try { donus.get() } catch (_: Exception) {}
        } catch (_: Exception) {
        } finally {
            kapat(hedef)
            kapat(istemci)
            Durum.acikBaglanti.decrementAndGet()
        }
    }

    private fun kopyala(giris: InputStream, cikis: OutputStream, sayac: AtomicLong) {
        val tampon = ByteArray(32 * 1024)
        try {
            while (true) {
                val n = giris.read(tampon)
                if (n < 0) break
                cikis.write(tampon, 0, n)
                sayac.addAndGet(n.toLong())
            }
        } catch (_: IOException) {
        }
    }

    private fun kapat(s: Socket?) {
        if (s == null) return
        aciklar.remove(s)
        try { s.close() } catch (_: Exception) {}
    }

    private fun kapat(s: ServerSocket?) {
        try { s?.close() } catch (_: Exception) {}
    }
}
