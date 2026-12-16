# Çorbacı Simülatörü

Çorba dükkanı işletme oyunu. **Oyna:** https://lincolnn616161.github.io/corbaci/

## Klasörler

| Yol | İçerik |
|---|---|
| `src/corbaci.html` | Oyunun kaynağı (tek dosya) |
| `index.html` | Sitede yayınlanan oyun — `python3 tools/build_site.py` ile `src/` klasöründen üretilir |
| `android/` | Android uygulaması. Oyunu her açılışta siteden günceller, internet yoksa son sürümle çalışır |
| `.github/workflows/android.yml` | AAB ve APK'yı derleyip **android** sürümüne yükler |
| `firestore.rules` | Firebase güvenlik kuralları (Firebase konsolu › Firestore › Rules) |
| `gizlilik.html`, `hesap-silme.html` | Gizlilik politikası ve hesap silme sayfaları |
| `store/` | Google Play görselleri, metinleri ve form cevapları (`store/MAGAZA.md`) |

## Güncellemeler nasıl yayılır

- **Oyun:** `index.html` değişince GitHub Pages siteyi 1–2 dakikada günceller. Android uygulaması da bir sonraki açılışta yeni sürümü yükler; APK yeniden kurulmaz.
- **Android kabuğu:** `android/` değişince iş akışı yeni AAB/APK üretir; yalnız `versionCode`/`versionName` artırılır. İş akışı `corbaci.json` dosyasını yayınlar, 1.3 ve sonrası uygulamalar bunu görüp oyunda **Şimdi güncelle** penceresi açar; APK uygulamanın içinden indirilip kurulur (kayıt korunur). GitHub APK'sı `web`, Play AAB'si `play` türüyle derlenir; Play sürümünde kendini güncelleme kapalıdır, güncellemeyi Play yapar. 1.2 ve öncesi için oyundaki `NATIVE_LATEST` son bir kez elle kurulum ister.

## İndirme

- APK (telefona kurmak için): https://github.com/lincolnn616161/corbaci/releases/latest/download/corbaci.apk
- AAB (Google Play için): https://github.com/lincolnn616161/corbaci/releases/latest/download/corbaci.aab

## Kurulum notları

- **İmza:** depo ayarlarında iki gizli değer gerekir: `CORBACI_KEYSTORE` (anahtarın base64 hali) ve `CORBACI_KEYSTORE_PASSWORD`. Anahtar asla depoya konmaz; yedeği sahibinde durur.
- **Yönetici:** Firebase konsolu › Firestore › `admins` koleksiyonunda, belge kimliği oyuncu kimliği (oyunda Ayarlar › Oyuncu kimliğini kopyala) olan bir belge yöneticiyi tanımlar.
