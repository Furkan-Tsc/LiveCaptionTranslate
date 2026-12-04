# Live Caption Translate — Canlı Altyazı Çeviri (LSPosed / Vector)

[![Android 13-16](https://img.shields.io/badge/Android-13%20%E2%80%93%2016-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![LSPosed / Vector](https://img.shields.io/badge/LSPosed%20%2F%20Vector-API%2082%2B-blue)](https://github.com/LSPosed)
[![Build APK](https://github.com/Furkan-Tsc/LiveCaptionTranslate/actions/workflows/build.yml/badge.svg)](https://github.com/Furkan-Tsc/LiveCaptionTranslate/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/Furkan-Tsc/LiveCaptionTranslate?label=Release)](https://github.com/Furkan-Tsc/LiveCaptionTranslate/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

> 🌍 **Dil / Language:** **Türkçe** | [English (README.md)](README.md) | [Changelog](CHANGELOG.md)

Google'ın **Canlı Altyazı** (`com.google.android.as` — Android System Intelligence) penceresine **Türkçe** dahil 100+ dilde **gerçek zamanlı çeviri** desteği ekleyen bir Xposed / LSPosed / Vector modülüdür.

---

## Neden Bu Modüle İhtiyaç Var?

Samsung One UI, Xiaomi HyperOS, OnePlus OxygenOS gibi Pixel dışındaki Android cihazların büyük bölümünde Google, Android System Intelligence (`com.google.android.as`) uygulamasının `oemfull` derlemesini dağıtır. Bu OEM derlemelerinde `TranslateConfig` bilerek `Optional.empty()` olarak bağlanır ve cihaz içi çeviri motoru (`aiai.translate`) derleme aşamasında silinir — bu yüzden **Canlı Altyazı ayarlarında "Çevir" seçeneği hiç görünmez**.

**Live Caption Translate**, silinmiş OEM ayarlarını zorlamak yerine doğrudan `com.google.android.as:captions` sürecindeki canlı altyazı `TextView` bileşenini (`captions_text`) kancalar, konuşma akışını gerçek zamanlı çevirir ve seçiminize göre ya **sadece çeviriyi** ya da **orijinal + çeviri** çift satırlı görünümü doğrudan yerel altyazı kutusunda gösterir.

---

## Özellikler

- **Google Canlı Altyazı içinde anlık çeviri:** Medya, video, ses kaydı ve arama altyazılarında çalışır.
- **Altyazı kutusunda hızlı aç/kapat hapı** (`Çevir: TR` / `Çevir: Kapalı`):
  - **Tek dokunuş:** Çeviriyi anında açıp kapatır.
  - **Uzun basma:** İzlediğiniz uygulamadan çıkmadan modül ayarlarını açar.
- **Canlı Altyazı Ayarlarında kısayol:** `CaptionsSettingsActivity` içinde doğrudan modül ayarlarına açılan buton ekler.
- **İki farklı görünüm modu:**
  - **Sadece Çeviri (Kompakt)**
  - **Orijinal + Çeviri (Çift Satır)**
- **Cümle bütünlüklü tek-akış çeviri:** Biten cümleler önbelleğe alınır; devam eden cümleler kelime kelime karıştırılmadan anlamlı öbek halinde çevrilir (aynı kutuda yarı Türkçe / yarı İngilizce birleşim oluşmaz).
- **Video durduğunda bekleme toleransı (varsayılan 5 sn):** Medya durakladığında son çeviri anında tamamlanır ve altyazı kutusu seçtiğiniz süre kadar (0 / 3 / 5 / 8 / 10 saniye) ekranda tutulur.
- **100+ dil desteği:** Kaynak dili otomatik algılar; Türkçe, İngilizce, Almanca, Fransızca, İspanyolca, Rusça, Japonca, Korece, Arapça gibi diller arasında çift yönlü çalışır.
- **Gradle gerektirmeyen hafif derleme:** Doğrudan `javac`, `aapt2`, `d8`, `zipalign` ve `apksigner` ile saniyeler içinde APK üretir.

---

## Sadece Samsung'da mı, Yoksa Tüm Android Cihazlarda mı Çalışır?

**Hayır, sadece Samsung'a özel değildir — Google Canlı Altyazı (`com.google.android.as`) kullanan tüm rootlu Android 13–16 cihazlarda çalışır.**

Android sistemi, `com.google.android.as` uygulamasını (Private Compute Core) `<allow-association>` kurallarıyla diğer uygulamalardan izole eder ve `INTERNET` izni vermez. Bu modül hem genel Android hem de Samsung cihazlarda sorunsuz çalışmak için **2 katmanlı IPC köprüsü** kullanır:

| Ortam | IPC Çalışma Yöntemi | LSPosed / Vector Kapsamı | Yeniden Başlatma |
| :--- | :--- | :--- | :--- |
| **Genel Android 13–16**<br>*(Pixel, AOSP, LineageOS, OnePlus, Motorola, Nothing OS vb. ve Samsung)* | `system_server` içindeki `ActivityManagerService.validateAssociationAllowedLocked` metodunu kancalayarak `com.google.android.as` ile modül arasındaki doğrudan iletişime izin verir. | • `com.google.android.as`<br>• `android` *(Sistem Çerçevesi)* | **Evet** *(`android` için 1 kez reboot)* |
| **Samsung One UI Modu**<br>*(Rebootsuz alternatif — S23 Ultra One UI 8.5 / Android 16'da doğrulandı)* | Doğrudan erişim engellenirse otomatik olarak `/product/etc/sysconfig/google.xml` içinde izinli olan `com.android.systemui` (`PluginLockProvider`) üzerinden güvenli röle geçişi yapar. | • `com.google.android.as`<br>• `com.android.systemui` | **Hayır** *(SystemUI ve ASI yeniden başlatması yeterli)* |

### Gereksinimler

- Android **13 ve üzeri** (`minSdk 33`, `targetSdk 36`)
- **Root** + **LSPosed** (veya **Vector LSPosed** / Zygisk-Next)
- Canlı Altyazı destekleyen **Google Android System Intelligence** (`com.google.android.as`)
- İnternet bağlantısı (`com.google.android.as` çevrimdışı izole kalmaya devam eder; ağ çeviri istekleri yalnızca bu modülün `TranslateBridgeProvider` servisi üzerinden yapılır)

> **Xiaomi / HyperOS / ColorOS notu:** Bazı üretici ROM'ları Google Canlı Altyazı yerine kendi özel altyazı sistemini kullanır. Modülün çalışması için cihazda aktif altyazı sağlayıcısının Google (`com.google.android.as`) olması gerekir.

---

## Kurulum

1. **APK'yı indirin ve yükleyin:**
   - En güncel APK'yı [GitHub Releases](https://github.com/Furkan-Tsc/LiveCaptionTranslate/releases/latest) sayfasından (veya [GitHub Actions](https://github.com/Furkan-Tsc/LiveCaptionTranslate/actions) çıktılarından) indirin.
   - Standart Android / LSPosed: `LiveCaptionTranslate.apk` dosyasını normal şekilde kurun.
   - **Vector LSPosed (`vectord`) kullanıcıları:** `incfs` kaynaklı APK okuma hatasını önlemek için `--no-incremental` ile kurun:
     ```bash
     adb install --no-incremental -r LiveCaptionTranslate.apk
     ```
2. **LSPosed / Vector Manager'da modülü etkinleştirin** ve kapsamı seçin:
   - **Önerilen (Tüm Android cihazlar):**
     - `Android System Intelligence` (`com.google.android.as`)
     - `Sistem Çerçevesi` (`android`)
     - *(İsteğe bağlı — Samsung'da rebootsuz yedek için)* `Sistem Arayüzü` (`com.android.systemui`)
   - **Samsung rebootsuz seçenek:**
     - `com.google.android.as`
     - `com.android.systemui`
3. **Pil optimizasyonunu kapatın:** Arka planda çalışan çeviri köprüsünün sistem tarafından uyutulmaması için **Canlı Altyazı Çeviri** uygulamasını pil kısıtlamasından muaf tutun ("Kısıtlanmamış"):
   ```bash
   adb shell dumpsys deviceidle whitelist +com.s23u.livecaption.translate
   ```
4. **Cihazı yeniden başlatın** (`android` kapsamı seçildiyse) ya da Samsung rebootsuz modda `com.android.systemui` ve `com.google.android.as` süreçlerini yeniden başlatın.
5. **Canlı Altyazı Çeviri** uygulamasını açıp **Hedef Dil** seçin, **Çeviriyi Test Et** ile doğrulayın ve cihazın **Canlı Altyazı** özelliğini açın.

---

## Kaynak Koddan Derleme

Gradle veya Android Studio gerektirmez — yalnızca **JDK 17+** ve **Android SDK** (API 33+ platform ve `build-tools`) yeterlidir.

### Windows (PowerShell)
```powershell
.\build.ps1
```
Çıktı: `build\LiveCaptionTranslate.apk`

Kendi imza dosyanızla derlemek için:
```powershell
.\build.ps1 -Keystore "C:\yol\release.jks" -StorePass "sifre" -KeyAlias "alias" -KeyPass "sifre"
```

### Linux / macOS
```bash
chmod +x build.sh
./build.sh
```
Çıktı: `build/LiveCaptionTranslate.apk`

Her iki betik de `KEYSTORE_PATH`, `KEYSTORE_PASS`, `KEY_ALIAS`, `KEY_PASS` ortam değişkenlerini destekler. Belirtilmezse otomatik olarak yerel bir `build/debug.keystore` oluşturulur (`.gitignore` tarafından hariç tutulur).

---

## Sorun Giderme

- **Modül Vector LSPosed'da yüklenmiyorsa (`apk_path=""`):** APK'yı incremental mod olmadan kurun (`adb install --no-incremental -r LiveCaptionTranslate.apk`).
- **`SystemUI relay inactive` / Seçilen hedef dil uygulanmıyorsa:** LSPosed/Vector kapsamında `Sistem Çerçevesi (android)` seçip cihazı **1 kez yeniden başlatın**; veya Samsung One UI'da `com.android.systemui` kapsamını seçip SystemUI ile `com.google.android.as` süreçlerini yeniden başlatın.
- **Arka planda çeviri duruyorsa:** `com.s23u.livecaption.translate` için pil optimizasyonunu **Kısıtlanmamış** yapın veya `adb shell dumpsys deviceidle whitelist +com.s23u.livecaption.translate` komutunu çalıştırın.

---

## Depo Yapısı

```text
LiveCaptionTranslate/
├── .github/
│   ├── ISSUE_TEMPLATE/             # Hata ve özellik isteği şablonları
│   └── workflows/build.yml         # CI APK derleme + tag push ile otomatik Release
├── assets/xposed_init              # Xposed giriş sınıfı tanımı
├── res/                            # Metinler, simge ve varsayılan LSPosed kapsamları
├── src/com/s23u/livecaption/translate/
│   ├── HookEntry.java              # ASI altyazı, bekleme süresi, AMS & SystemUI IPC kancaları
│   ├── MainActivity.java           # Modül ayarları ve canlı çeviri test arayüzü
│   ├── PrefsStore.java             # SharedPreferences ve yapılandırma yardımcıları
│   ├── TranslateBridgeProvider.java# Ağ çeviri isteklerini yöneten ContentProvider
│   └── TranslationEngine.java      # HTTP keep-alive çeviri motoru ve LRU önbellek
├── xposed-stubs/                   # Derleme için minimal Xposed API stub sınıfları
├── AndroidManifest.xml
├── build.ps1                       # Taşınabilir Windows derleme betiği
├── build.sh                        # Taşınabilir Linux/macOS/CI derleme betiği
├── CHANGELOG.md
├── LICENSE
├── README.md
└── README.tr.md
```

---

## Gizlilik ve Sorumluluk Reddi

- Google'ın `oemfull` OEM paketlerinde cihaz içi çeviri motoru çıkarıldığı için, modül içinde çeviri **açık olduğu sürece** ekrandaki aktif altyazı metinleri çevrilmek üzere `https://translate.googleapis.com/translate_a/single` uç noktasına gönderilir.
- Hassas konuşmalar veya çağrılar sırasında altyazı kutusundaki **hızlı dokunma hapına** basarak (`Çevir: Kapalı`) çeviriyi anında durdurabilirsiniz.
- Proje [MIT Lisansı](LICENSE) altında paylaşılmaktadır.
