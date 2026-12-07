package com.pillowxx.tilkiproxy

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {

    private val krem = Color.parseColor("#F3E2C0")
    private val koyu = Color.parseColor("#2B1D14")
    private val ahsap = Color.parseColor("#5A3A22")
    private val turuncu = Color.parseColor("#E8743B")
    private val yesil = Color.parseColor("#6FBF5A")
    private val soluk = Color.parseColor("#B79C7A")

    private lateinit var durumYazi: TextView
    private lateinit var adresYazi: TextView
    private lateinit var portKutu: EditText
    private lateinit var dugme: TextView
    private lateinit var sayacYazi: TextView

    private val saat = Handler(Looper.getMainLooper())
    private val yenileyici = object : Runnable {
        override fun run() {
            yenile()
            saat.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(arayuz())
    }

    override fun onResume() {
        super.onResume()
        saat.post(yenileyici)
    }

    override fun onPause() {
        saat.removeCallbacks(yenileyici)
        super.onPause()
    }

    // ------------------------------------------------------------- Arayüz

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun yazi(metin: String, boyut: Float, renk: Int, kalin: Boolean = false) = TextView(this).apply {
        text = metin
        textSize = boyut
        setTextColor(renk)
        typeface = Typeface.create(Typeface.MONOSPACE, if (kalin) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun kutu(dolgu: Int, kenar: Int) = GradientDrawable().apply {
        setColor(dolgu)
        cornerRadius = dp(6).toFloat()
        setStroke(dp(2), kenar)
    }

    private fun arayuz(): View {
        val kok = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }
        val tamGenislik = { ust: Int ->
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(ust) }
        }

        val tilki = ImageView(this).apply {
            val d = getDrawable(R.drawable.tilki)
            (d as? BitmapDrawable)?.isFilterBitmap = false // pikseller keskin kalsın
            setImageDrawable(d)
        }
        kok.addView(tilki, LinearLayout.LayoutParams(dp(96), dp(96)))

        kok.addView(yazi("Tilki Proxy", 24f, krem, kalin = true).apply { gravity = Gravity.CENTER }, tamGenislik(8))

        durumYazi = yazi("", 15f, soluk).apply { gravity = Gravity.CENTER }
        kok.addView(durumYazi, tamGenislik(4))

        // Bağlanılacak adres
        val adresPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = kutu(krem, ahsap)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        adresPanel.addView(yazi("BİLGİSAYARA GİRİLECEK ADRES", 11f, ahsap, kalin = true))
        adresYazi = yazi("", 19f, koyu, kalin = true).apply {
            setTextIsSelectable(true)
            setPadding(0, dp(6), 0, 0)
        }
        adresPanel.addView(adresYazi)
        kok.addView(adresPanel, tamGenislik(20))

        // Port
        val portSatir = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        portSatir.addView(yazi("Port", 15f, krem), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        portKutu = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(5))
            setText(kayitliPort().toString())
            setTextColor(krem)
            textSize = 16f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            background = kutu(ahsap, soluk)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        portSatir.addView(portKutu, LinearLayout.LayoutParams(dp(110), LinearLayout.LayoutParams.WRAP_CONTENT))
        kok.addView(portSatir, tamGenislik(16))

        // Başlat / Durdur
        dugme = yazi("", 18f, koyu, kalin = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            isClickable = true
            setOnClickListener { if (Durum.calisiyor) durdur() else baslat() }
        }
        kok.addView(dugme, tamGenislik(16))

        sayacYazi = yazi("", 13f, soluk).apply { setLineSpacing(dp(3).toFloat(), 1f) }
        kok.addView(sayacYazi, tamGenislik(16))

        val yardim = yazi(
            "NASIL KULLANILIR\n" +
                "1. Telefonda hotspot'u (ya da USB bağlantı paylaşımını) aç, bilgisayarı bağla.\n" +
                "2. Burada Başlat'a bas.\n" +
                "3. Windows: Ayarlar > Ağ ve İnternet > Ara sunucu > El ile ara sunucu kurulumu. " +
                "Yukarıdaki adresi ve portu gir.\n\n" +
                "Aynı port hem HTTP/HTTPS hem SOCKS5 proxy olarak çalışır. " +
                "Yalnızca yerel ağdaki cihazlar bağlanabilir.",
            12f, soluk
        ).apply { setLineSpacing(dp(2).toFloat(), 1f) }
        kok.addView(yardim, tamGenislik(24))

        return ScrollView(this).apply {
            isFillViewport = true
            addView(kok)
        }
    }

    // -------------------------------------------------------------- Eylem

    private fun ayarlar() = getSharedPreferences(ProxyServisi.AYARLAR, Context.MODE_PRIVATE)

    private fun kayitliPort() = ayarlar().getInt(ProxyServisi.AYAR_PORT, 8080)

    private fun baslat() {
        val port = portKutu.text.toString().toIntOrNull()
        if (port == null || port !in 1024..65535) {
            Durum.hata = "Port 1024 ile 65535 arasında olmalı."
            yenile()
            return
        }
        ayarlar().edit().putInt(ProxyServisi.AYAR_PORT, port).apply()
        Durum.hata = null

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        startForegroundService(Intent(this, ProxyServisi::class.java))
        saat.postDelayed({ yenile() }, 300)
    }

    private fun durdur() {
        stopService(Intent(this, ProxyServisi::class.java))
        saat.postDelayed({ yenile() }, 300)
    }

    private fun yenile() {
        val acik = Durum.calisiyor
        val port = if (acik) Durum.port else (portKutu.text.toString().toIntOrNull() ?: kayitliPort())

        val hata = Durum.hata
        durumYazi.text = hata ?: if (acik) "● Çalışıyor" else "○ Kapalı"
        durumYazi.setTextColor(if (hata != null) turuncu else if (acik) yesil else soluk)

        val adresler = Ag.yerelAdresler()
        adresYazi.text = if (adresler.isEmpty()) {
            "Hotspot'u ya da USB\nbağlantı paylaşımını aç"
        } else {
            adresler.joinToString("\n") { "${it.ip} : $port   (${it.tur})" }
        }
        adresYazi.textSize = if (adresler.isEmpty()) 15f else 17f

        portKutu.isEnabled = !acik
        portKutu.alpha = if (acik) 0.5f else 1f

        dugme.text = if (acik) "DURDUR" else "BAŞLAT"
        dugme.background = kutu(if (acik) krem else turuncu, ahsap)

        sayacYazi.text = if (!acik && Durum.toplamBaglanti.get() == 0L) "" else buildString {
            append("Bağlantı: ${Durum.acikBaglanti.get()} açık, ${Durum.toplamBaglanti.get()} toplam\n")
            append("İndirilen: ${boyut(Durum.alinan.get())}\n")
            append("Yüklenen:  ${boyut(Durum.gonderilen.get())}")
            val red = Durum.reddedilen.get()
            if (red > 0) append("\nReddedilen (yerel ağ dışı): $red")
            Durum.sonReddedilen?.let { append("\nSon reddedilen: $it") }
        }
    }

    private fun boyut(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(Locale("tr"), "%.1f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(Locale("tr"), "%.1f MB", b / 1048576.0)
        else -> String.format(Locale("tr"), "%.2f GB", b / 1073741824.0)
    }
}
