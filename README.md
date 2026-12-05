# Sky Agent

Aplikasi Android (Kotlin + Jetpack Compose) untuk mengelola sampai 8 profil/akun muse.ai dalam WebView terpisah per slot, menampilkan pemakaian mingguan dan token tambahan tiap profil, serta me-refresh data pemakaian secara berkala di latar belakang.

## Fitur

- Sampai 8 profil, masing-masing dengan sesi WebView sendiri (slot 0–7)
- Kartu profil: status login, rencana, persentase pemakaian mingguan, token tambahan, dan tanggal reset
- Refresh manual per profil, otomatis saat data basi (>10 menit), dan periodik via WorkManager (~1 jam)
- Log diagnostik ke `Download/sky-agent-log.txt` (tanpa cookie/token)

## Build

Butuh JDK 17 dan Gradle 8.7 (atau Android Studio terbaru):

```
gradle assembleDebug
```

APK debug dihasilkan di `app/build/outputs/apk/debug/app-debug.apk`.
Build lewat GitHub Actions juga tersedia (workflow **Android CI**) dan mengunggah APK sebagai artifact.

## Teknologi

- Kotlin 2.0.20, AGP 8.5.2, Gradle 8.7
- Jetpack Compose (Material 3), AndroidX WebKit, WorkManager
- Package: `id.sky70.skyagent` — minSdk 26, targetSdk 34
