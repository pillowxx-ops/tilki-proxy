package com.pillowxx.tilkiproxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** Proxy'yi ekran kapalıyken de açık tutan ön plan servisi. */
class ProxyServisi : Service() {

    companion object {
        const val DURDUR = "com.pillowxx.tilkiproxy.DURDUR"
        const val AYARLAR = "ayarlar"
        const val AYAR_PORT = "port"
        private const val KANAL = "proxy"
        private const val BILDIRIM_NO = 1
    }

    private var sunucu: ProxySunucu? = null
    private var kilit: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == DURDUR) {
            stopSelf()
            return START_NOT_STICKY
        }

        val port = getSharedPreferences(AYARLAR, Context.MODE_PRIVATE).getInt(AYAR_PORT, 8080)
        val bildirim = bildirimOlustur(port)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(BILDIRIM_NO, bildirim, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(BILDIRIM_NO, bildirim)
        }

        if (sunucu == null) {
            try {
                val s = ProxySunucu(port)
                s.baslat()
                sunucu = s
                Durum.sifirla()
                Durum.port = port
                Durum.hata = null
                Durum.calisiyor = true
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                kilit = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tilkiproxy:servis").also { it.acquire() }
            } catch (e: Exception) {
                Durum.calisiyor = false
                Durum.hata = "Port $port açılamadı: ${e.message}"
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        sunucu?.durdur()
        sunucu = null
        Durum.calisiyor = false
        kilit?.let { if (it.isHeld) it.release() }
        kilit = null
        super.onDestroy()
    }

    private fun bildirimOlustur(port: Int): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(KANAL, "Proxy durumu", NotificationManager.IMPORTANCE_LOW)
        )

        val ac = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val durdur = PendingIntent.getService(
            this, 1, Intent(this, ProxyServisi::class.java).setAction(DURDUR), PendingIntent.FLAG_IMMUTABLE
        )
        val adres = Ag.yerelAdresler().firstOrNull()?.let { "${it.ip}:$port" } ?: "port $port"

        return Notification.Builder(this, KANAL)
            .setSmallIcon(R.drawable.ic_bildirim)
            .setContentTitle("Tilki Proxy çalışıyor")
            .setContentText(adres)
            .setOngoing(true)
            .setContentIntent(ac)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_bildirim), "Durdur", durdur
                ).build()
            )
            .build()
    }
}
