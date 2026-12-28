<div align="center">

<img src="app/src/main/res/drawable/enbees_logo.png" alt="Logo Enbees Music" width="132" />

# Enbees Music

**Pemutar musik Hi-Res untuk Android — koleksi offline, streaming online, dan pengalaman mendengarkan yang terasa premium.**

Enbees Music memadukan pemutar audio lokal berkualitas tinggi dengan pencarian dan streaming lagu online, lirik tersinkronisasi, equalizer, serta tampilan vinyl khas berwarna coklat dan emas. Satu aplikasi untuk koleksi FLAC/WAV kamu dan lagu-lagu yang ingin kamu dengarkan saat itu juga.

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-UI-4285F4?logo=jetpackcompose&logoColor=white)
![Media3](https://img.shields.io/badge/Media3-ExoPlayer-FF6F00)

[Unduh APK Terbaru](https://github.com/nbsindunata/ENBEES-MUSIC/releases/tag/latest) · [Lihat Semua Rilis](https://github.com/nbsindunata/ENBEES-MUSIC/releases)

</div>

> ⚠️ **Update penting:** Enbees Music sekarang memakai tanda tangan resmi. Kalau update gagal dipasang, uninstall dulu aplikasi lama, lalu install versi terbaru. Setelah ini update normal lagi.

---

## Fitur Unggulan

### 🎧 Audio Hi-Res & Koleksi Offline
- Memutar koleksi musik lokal, termasuk format lossless seperti **FLAC** dan **WAV**.
- Badge kualitas audio pada lagu, supaya kamu tahu format dan mutu file yang sedang diputar.
- Pemindaian perpustakaan lokal dengan artwork album.
- **Library satu baris ramping**: Track, Hi-Res, Album, Artis, Folder — dengan pilihan **Local / Beranda Online** dan pencarian di atasnya; daftar di bawah mengikuti pilihanmu, header melipat saat di-scroll.
- Unduh lagu online untuk didengarkan kembali secara offline.

### 🔌 Jalur Audio Serius
- Dukungan **USB DAC** dengan jalur *bit-perfect* untuk pendengar yang peduli pada kemurnian sinyal.
- Informasi pipeline audio yang sedang aktif, dari sumber lagu sampai perangkat output.
- **Equalizer** lengkap dengan preset dan preset custom buatanmu sendiri.

### 🌐 Streaming & Pencarian Online
- Cari dan putar lagu dari katalog online langsung di dalam aplikasi, tanpa berpindah aplikasi.
- **Taste**: pilih genre/artis favoritmu dan Beranda Online mengikuti selera itu saja — lagu original saja, tanpa skit, cover, remix, atau kompilasi. Genre global memakai query Inggris, genre Indonesia memakai query Indonesia.
- Tanpa Taste, beranda mengambil **tangga lagu resmi YouTube Music Charts** (global lalu Indonesia), dengan cadangan otomatis ke cara lama bila chart tidak terbaca. *(Kanal pengembangan.)*
- Klik lagu di beranda dan radio resmi YouTube Music mengisi antrean; pencarian manual multi-platform mengurutkan kualitas tertinggi di atas.
- Pemulihan otomatis bila stream gagal, dengan percobaan jalur cadangan sebelum menyerah.

### 🎤 Lirik Tersinkronisasi
- Lirik online yang mengikuti jalannya lagu baris demi baris.
- Tampilan lirik gaya karaoke untuk ikut bernyanyi.

### 📀 Tampilan & Layout Pemutar
- **11 layout pemutar**: Enbees Signature, Turntable Vinyl, Kaset Retro, Radio Klasik, MiniDisc Y2K, Poster Penuh, Speaker Woofer, Reel-to-Reel Studio, Gunungan, Osiloskop Hi-Res, dan **Roda Klasik** — pemutar putih klasik dengan roda klik untuk volume, kotak layar Now Playing, indikator baterai aktif, dan refleksi artwork.
- **20 tema** dengan suasana berbeda, dari Enbees Signature coklat-emas dan Naskah Kerajaan sampai Cyberpunk Neon, Tokyo Signal, Putih Bersih, dan Hitam OLED.
- Mode layar AOD (*always-on display*) bergaya vinyl, dengan palet warna yang menyesuaikan artwork.
- **Tema Custom**: pasang fotomu sendiri jadi wallpaper semua layar (Library, Playlist, Pengaturan, Equalizer), dipilih/ganti/hapus dari Pengaturan. *(Kanal pengembangan.)*
- **Player Custom**: fotomu jadi background player saja — artwork lagu di semua layout tetap asli. *(Kanal pengembangan.)*

### 🗂️ Playlist & Kebiasaan Mendengarkan
- Daftar putar cerdas dan playlist buatan sendiri.
- Statistik mendengarkan (*Insights*) untuk melihat kebiasaan dan lagu favoritmu.
- Pengingat durasi dengar dan *sleep timer*.
- Antarmuka multibahasa, termasuk Bahasa Indonesia dan Inggris.
- Kontrol pemutaran lengkap dari notifikasi, layar kunci, dan tombol media headset.

## Unduh

APK terbaru tersedia di halaman [Releases](https://github.com/nbsindunata/ENBEES-MUSIC/releases/tag/latest). Unduh file `Enbees Music.apk`, lalu pasang di perangkat Android 8.0 (API 26) atau lebih baru. Karena APK dipasang dari luar Play Store, Android mungkin meminta izin "instal aplikasi dari sumber ini" — itu normal untuk instalasi manual.

## Membangun dari Source

Prasyarat:

- JDK 21
- Android SDK (platform sesuai `compileSdk` di `app/build.gradle.kts`)
- Android Studio versi terbaru (disarankan)

```bash
git clone https://github.com/nbsindunata/ENBEES-MUSIC.git
cd ENBEES-MUSIC
./gradlew assembleDebug
```

APK hasil build ada di `app/build/outputs/apk/debug/`. Build resmi juga dijalankan otomatis lewat GitHub Actions pada setiap push ke `main`, dan hasilnya diterbitkan ke halaman Releases.

## Teknologi

| Bagian | Teknologi |
| --- | --- |
| Bahasa | Kotlin |
| Antarmuka | Jetpack Compose, Material 3 |
| Pemutaran | AndroidX Media3 (ExoPlayer, MediaSession) |
| Database lokal | Room |
| Jaringan | OkHttp, Ktor |
| Gambar | Coil |
| Build & rilis | Gradle, GitHub Actions |

## Status Proyek

Enbees Music masih dalam pengembangan aktif. Fitur streaming bergantung pada ketersediaan layanan pihak ketiga dan dapat berubah sewaktu-waktu; gunakan aplikasi ini sesuai ketentuan layanan terkait dan hormati hak cipta atas musik yang kamu dengarkan.

---

<div align="center">

**Enbees Music** — dengarkan koleksimu sebagaimana mestinya. 🎶

</div>
