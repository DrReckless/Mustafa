# Vokal Stüdyo 🎤

Ses kaydını alıp analiz eden, **otomatik autotune** uygulayan ve profesyonel bir
mastering zincirinden geçiren Android uygulaması.

## Özellikler

**1. Beat (altyapı)**
- Uygulama içinde beat üretme: Trap, Pop, R&B, Lo-fi, Afro/Reggaeton; ton, tempo ve süre seçilebilir.
  Davullar, 808, akorlar ve melodi sentezlenir; hazır örnek kullanılmaz, telif sorunu yoktur.
- Telefondan kendi beat'ini yükleme: ton (kroma analizi) ve tempo (BPM) otomatik bulunur.

**2. Kayıt**
- Beat kulaklıktan çalarken kayıt; beat ile vokal arasındaki gecikme cihaz zaman damgalarıyla ölçülüp otomatik düzeltilir.
- Söz defteri: sözler kayıt sırasında ekranda görünür.
- Hazır vokal dosyası içe aktarma ya da başka uygulamalardan "Paylaş → Vokal Stüdyo".

**3. Ses efektleri (8 paket)**
- Doğal, Pop, Rap/Trap, Robotik, Armoni, Koro, Eko (R&B), Telefon/Lo-fi.
- Nota bazlı autotune (YIN perde tespiti + formant korumalı TD-PSOLA); ton beat'ten, sesten ya da elle.
- Otomatik armoni (dizide üçlü yukarı / dörtlü aşağı), ses katlama (doubler), tempoya uygun ping-pong eko, lo-fi.
- Gürültü azaltma, noise gate, EQ, de-esser, kompresör, stereo reverb.

**4. Miks ve mastering**
- Vokal / beat seviyesi ve senkron ince ayarı (anında yeniden miks).
- 4 mastering karakteri: Dengeli, Sıcak, Parlak, Güçlü + yoğunluk ayarı. BS.1770 ses yüksekliği (-14 LUFS) ve -1 dBFS limiter.
- Ham / işlenmiş A/B karşılaştırma, perde grafiği.
- WAV / M4A kaydetme (miks ya da sadece vokal) ve paylaşma.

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
