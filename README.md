# Wave

Qualcomm cihazlar için sıfırdan yazılmış FM radyo uygulaması. Jetpack Compose ve Material 3 (Material You) ile yazıldı. LineageOS'un FM2 uygulamasına bağlı değil; yalnızca ROM'daki `qcom.fmradio` kütüphanesini ve FM donanımını kullanır.

- **Paket:** `com.android.wave`
- **En düşük Android sürümü:** 11 (API 30)
- **Test edilen cihaz:** Redmi Note 13 4G (sapphire, Helium FM)

## Özellikler

- **Dinleme:**
  - Frekans kadranı (sürükle veya dokun), ±adım, ileri/geri istasyon arama
  - RDS istasyon adı ve radyo metni, stereo/mono göstergesi
  - Kulaklık, hoparlör ve **Bluetooth** çıkışı
  - Ses düzeyi medya sesini izler; arama gelince susar, bitince devam eder
- **İstasyonlar:**
  - Bütün bandı tarama, favoriler, istasyonlara ad verme
  - İstasyon adına göre logoları internetten otomatik bulma (Radio Browser)
  - Değişken RDS metni gönderen istasyonlarda en sık görülen adı öğrenme
- **Kayıt:** Yayını AAC (`.m4a`) olarak `Recordings/Wave` klasörüne kaydetme; uygulama içinden dinleme, paylaşma, silme
- **Sistem:**
  - Medya bildirimi, kilit ekranı ve kulaklık/Bluetooth tuşları
  - Ana ekran widget'ı ve hızlı ayar kutucuğu
- **Görünüm:** Koyu/açık tema, dinamik renkler, saf siyah
- **Bölgeler:** Avrupa/Türkiye, Amerika, Japonya

## Nasıl çalışır

| Konu | Yöntem |
|---|---|
| Alıcı | `qcom.fmradio.FmReceiver` (`<uses-library>`), `/system_ext/lib64/libqcomfm_jni.so` |
| Kulaklık / hoparlör | Ses HAL'inin FM döngüsü (`handle_fm`, `fm_routing`), FM2 ile aynı |
| Bluetooth | FM tuner girişi `AudioRecord` ile okunur, `AudioTrack` ile Bluetooth cihazına çalınır |
| Kayıt | Aynı tuner girişi `MediaCodec` ile AAC'ye çevrilir |
| SELinux | `seapp_contexts` satırı uygulamayı FM2'nin `vendor_fm_app` alanına koyar |

FM için kablolu kulaklık takılı olmalıdır, çünkü kulaklık kablosu anten görevi görür. Ses hoparlörden ya da Bluetooth'tan çıksa da kulaklık takılı kalmalıdır.

## Kurulum

Wave'in FM donanımına erişmesi için bir kez ROM'a eklenmesi gerekir:

- Wave `/system_ext/priv-app/Wave` içinde durmalıdır.
- İzin dosyası ROM'da olmalıdır.
- Uygulama `vendor_fm_app` SELinux alanına alınmalıdır.

### 1. APK'yı Termux'ta derle

İmza için Rhythm'in anahtarı kullanılabilir. Wave platform anahtarı istemez.

```sh
git clone https://github.com/ozturkmutlu65/Wave ~/Wave
cp ~/Ritim-Music/keystore.properties ~/Ritim-Music/muzik.jks ~/Wave/
cd ~/Wave && ./gradlew assembleRelease
```

APK şu konumda oluşur: `app/build/outputs/apk/release/app-release.apk`

### 2. ROM'a ekle (sunucuda)

```sh
cd ~/mist
git clone https://github.com/ozturkmutlu65/Wave packages/apps/Wave
# Termux'ta derlenen APK'yı buraya kopyala:
#   packages/apps/Wave/rom/Wave.apk
cd device/xiaomi/sapphire && git fetch origin wave-fm && git merge origin/wave-fm && cd ~/mist
```

`wave-fm` dalı cihaz ağacına iki şey ekler:

- **`sepolicy/private/seapp_contexts`:**
  `user=_app isPrivApp=true name=com.android.wave domain=vendor_fm_app type=app_data_file levelFrom=all`
- **`device.mk`:** `PRODUCT_PACKAGES += Wave`

Sonra ROM'u her zamanki gibi derle ve kur.

### 3. Güncellemeler

Wave sistem uygulamasıdır. `pm install` ile güncellenirse FM kütüphanesini yükleyemez, çünkü Android güncellenmiş sistem uygulamalarını `/system_ext/lib64` kitaplıklarından ayırır. Bu yüzden yeni APK aşağıdaki iki yoldan biriyle kurulmalıdır:

- **Recovery ile:** APK'yı `/system_ext/priv-app/Wave/Wave.apk` üzerine kopyala (izin `644`) ve yeniden başlat.
- **ROM ile:** APK'yı `rom/Wave.apk` olarak koy ve ROM'u yeniden derle.

### KernelSU ile (ROM derlemeden)

`ksu/` klasöründeki modül Wave'i `/system_ext/priv-app/Wave` içine bindirir, izin dosyasını ekler ve FM HAL için SELinux kurallarını yükler.

```sh
pkg install zip
cd ~/Wave && ./gradlew assembleRelease && ./ksu/build.sh
```

`Wave-KernelSU.zip` dosyasını KernelSU yöneticisinden kur ve telefonu yeniden başlat. Güncellemek için aynı adımları tekrarla.

## Sorun giderme

```sh
logcat -s WaveTuner WaveAudio WaveRadio WaveRecorder WaveService FmReceiver
```

| Görünen | Anlamı |
|---|---|
| **FM alıcısına erişilemiyor** | Wave ROM'a eklenmemiş ya da `/system_ext/priv-app` dışında kurulmuş |
| **FM açılamadı** | FM HAL yanıt vermedi; SELinux reddi için `logcat \| grep avc` |
| **Anten yok** | Kablolu kulaklık takılı değil |

## Lisans

GPL-3.0
