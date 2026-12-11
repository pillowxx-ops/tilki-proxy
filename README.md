# 🦊 Tilki Proxy

Android telefonun internet bağlantısını, aynı ağdaki diğer cihazlarla **proxy üzerinden** paylaşan
küçük bir uygulama. Telefonda bir HTTP/HTTPS ve SOCKS5 proxy sunucusu çalıştırır; hotspot'a, aynı
Wi-Fi'a ya da USB bağlantı paylaşımına bağlı bilgisayar internete bu proxy üzerinden çıkar.

Telefonda VPN açıksa bilgisayar da o VPN üzerinden çıkmış olur.

<p align="center"><img src="docs/ekran.jpg" alt="Tilki Proxy çalışırken: bilgisayara girilecek adres, port, durdur düğmesi ve veri sayaçları" width="300"></p>

## Özellikler
- **Tek port, iki protokol:** aynı port (varsayılan 8080) hem HTTP/HTTPS hem SOCKS5 proxy olarak çalışır
- **Arka planda çalışır:** ekran kapalıyken de açık kalır; bildirimden tek dokunuşla durdurulur
- **Yalnızca yerel ağ:** hotspot, Wi-Fi ve USB'den gelen bağlantılar kabul edilir; mobil veri
  tarafından gelenler reddedilir
- **Telefon korunur:** proxy üzerinden telefonun kendi servislerine (`127.0.0.1` ve telefonun
  adresleri) bağlanılamaz
- **Canlı sayaç:** açık bağlantı sayısı, indirilen ve yüklenen veri
- Reklam, izleyici ve ek kütüphane yok; APK 1 MB'tan küçük

## Kurulum
1. [Sürümler](../../releases) sayfasından `tilki-proxy.apk` dosyasını telefona indir.
2. Dosyaya dokun; "bilinmeyen kaynaklardan yükleme" izni istenirse onayla.

Android 8.0 ve üstü gerekir.

## Kullanım
1. Telefonda hotspot'u (ya da USB bağlantı paylaşımını) aç ve bilgisayarı bağla.
2. Tilki Proxy'de **Başlat**'a bas. Ekranda bilgisayara girilecek adres ve port görünür.
3. Bilgisayarda proxy ayarını gir. Windows: Ayarlar > Ağ ve İnternet > Ara sunucu >
   El ile ara sunucu kurulumu.

Bazı telefonlar (Honor, Huawei, Xiaomi) arka plandaki uygulamaları kapatır. Bağlantı bir süre sonra
kesiliyorsa pil ayarlarından uygulamanın arka planda çalışmasına izin ver.

## Sınırlar
- Yalnızca **TCP** taşır. UDP kullanan trafik (çoğu çevrim içi oyunun maç trafiği, sesli aramalar)
  proxy'den geçmez.
- Yalnızca proxy ayarını tanıyan programlar proxy'yi kullanır.
- Parola koruması yoktur; yerel ağındaki herkes proxy'yi kullanabilir.

## Derleme
JDK 17 ve Android SDK (platform 35) gerekir.

```
gradlew assembleDebug     # APK: app/build/outputs/apk/debug/
gradlew testDebugUnitTest # proxy çekirdeğinin testleri
```

| Dosya | Görevi |
|---|---|
| `ProxySunucu.kt` | HTTP/HTTPS ve SOCKS5 proxy çekirdeği |
| `ProxyServisi.kt` | Proxy'yi arka planda açık tutan ön plan servisi |
| `MainActivity.kt` | Ekran: adres, port, başlat/durdur, sayaçlar |

> Kişisel bir hobi projesidir. Bağlantı paylaşımıyla ilgili operatör koşullarına uymak
> kullanıcının sorumluluğundadır.
