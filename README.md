# Vokal Stüdyo 🎤

Ses kaydını alıp analiz eden, **otomatik autotune** uygulayan ve profesyonel bir
mastering zincirinden geçiren Android uygulaması.

## Özellikler

- **Kayıt:** 44.1 kHz mono, mümkünse otomatik kazanç kontrolü kapalı (`UNPROCESSED` kaynak).
- **İçe aktarma:** Telefondaki MP3 / M4A / WAV / OGG dosyaları ya da başka uygulamalardan "Paylaş → Vokal Stüdyo".
- **Analiz:**
  - YIN algoritmasıyla kare kare perde (nota) tespiti
  - Krumhansl-Schmuckler yöntemiyle otomatik ton (gam) tespiti
  - Ortalama detone miktarı (cent) ve perde grafiği
- **Autotune:** Seçili gamdaki en yakın notaya çekme. Formantı koruyan **TD-PSOLA** perde kaydırma kullanır.
  Düzeltme hızı, autotune gücü ve doğallık (vibrato koruma) ayarlanabilir.
- **Mastering zinciri:** Spektral gürültü azaltma → noise gate → EQ (alçak kesim, çamur temizliği, netlik, parlaklık)
  → de-esser → kompresör → stereo reverb → BS.1770 ses yüksekliği normalizasyonu (-14 LUFS) → limiter (-1 dBFS).
- **Hazır ayarlar:** Doğal, Pop, Rap/Trap, Robotik.
- **A/B karşılaştırma:** Çalarken ham ve işlenmiş kayıt arasında anında geçiş.
- **Dışa aktarma:** WAV (kayıpsız) veya M4A (AAC 256 kbps) olarak `Müzik/Vokal Stüdyo` klasörüne kaydetme ve paylaşma.

Tüm ses işleme kodu (`app/src/main/java/com/mustafa/vokalstudyo/dsp`) saf Kotlin ile yazılmıştır;
harici bir ses kütüphanesi kullanılmaz ve internet bağlantısı gerekmez.

## APK'yı indirme

Her `push` işleminde GitHub Actions APK'yı otomatik derler:

1. GitHub'da depoya gidin → **Actions** sekmesi → en son **"APK derle"** çalışması.
2. Sayfanın altındaki **Artifacts** bölümünden `VokalStudyo-APK` dosyasını indirin (zip içinde APK var).
3. APK'yı telefona atıp açın. "Bilinmeyen kaynaklardan yüklemeye izin ver" seçeneğini onaylayın.

### Kalıcı imza (isteğe bağlı)

Varsayılan olarak her derleme farklı bir hata ayıklama anahtarıyla imzalanır, bu yüzden yeni sürümü
kurmadan önce eskisini kaldırmanız gerekebilir. Güncellemelerin doğrudan üzerine kurulması için kendi
anahtarınızı oluşturup depo **Settings → Secrets and variables → Actions** kısmına ekleyin:

```bash
keytool -genkeypair -v -keystore release.jks -alias vokal -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.jks   # çıktıyı SIGNING_KEYSTORE_BASE64 olarak ekleyin
```

Ayrıca `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` (ör. `vokal`) ve `SIGNING_KEY_PASSWORD` gizli değişkenlerini ekleyin.

## Yerelde derleme

```bash
./gradlew :app:testDebugUnitTest --tests 'com.mustafa.vokalstudyo.dsp.*'   # DSP testleri
./gradlew :app:assembleRelease                                             # APK: app/build/outputs/apk/release/
```

Android SDK (platform 35) ve JDK 17+ gerekir.

## En iyi sonuç için ipuçları

- Sessiz bir odada, telefonu ağzınızdan ~20 cm uzakta tutarak kayıt yapın.
- Beat üzerine söylüyorsanız beat'i **kulaklıktan** dinleyin; kayıtta sadece sesiniz olmalı.
- Ton yanlış tespit edilirse tonu elle seçin ya da "Kromatik" modu kullanın.
