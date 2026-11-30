# ♞ Catur Overlay

Overlay catur melayang untuk Android, bertenaga **Stockfish asli** (kekuatan level Stockfish):
menampilkan **langkah terbaik** (panah hijau di atas papan aplikasi catur apa pun), 3 variasi
terbaik, evaluasi, penjelasan posisi dalam bahasa Indonesia, dan **merekam layar menjadi video MP4**.

> **Fair play.** Gunakan untuk analisis, latihan, melawan bot, dan mengulas partai sendiri.
> Jangan dipakai pada partai online berperingkat atau turnamen: itu melanggar aturan chess.com,
> lichess, dan situs lain, dan akun bisa diblokir.

## Fitur
- **Stockfish 19** dikompilasi untuk Android arm64 langsung di GitHub Actions dan dijalankan lewat
  protokol UCI (multi-thread, NNUE, 3 variasi/MultiPV). Bila Stockfish tidak bisa jalan
  (mis. HP 32-bit), aplikasi otomatis memakai mesin Java cadangan yang lebih lemah.
- **Rekam layar → video MP4** (H.264). Tombol **Rekam ●** di panel overlay. Video tersimpan di galeri:
  `Movies/CaturOverlay` (Android 10+) atau `Android/data/com.catur.overlay/files/Movies/CaturOverlay`.
  Rekaman berjalan walau papan belum dikalibrasi.
- **Panah langkah terbaik** di atas papan asli. Kalibrasi sekali dengan menyeret kotak mengikuti papan.
- **Auto-analisis**: membaca perubahan tiap kotak papan di layar untuk mengikuti langkah kedua pihak,
  lalu menganalisis posisi terbaru. Tanpa pengenalan bidak: posisi sebelumnya diketahui, cukup
  mencocokkan langkah legal dengan kotak yang berubah.
- **Penjelasan**: fase permainan, nama pembukaan, bidak terancam, keselamatan raja, bidak lolos,
  peluang menang, dan saran strategi.
- Undo, ketuk dua kotak di papan mini untuk memasukkan langkah manual, balik papan (main hitam),
  atur posisi dari FEN, atur waktu analisis (1 / 2 / 5 detik).

## Cara pakai
1. Pasang APK, buka aplikasi, tekan **1. Izinkan tampil di atas aplikasi lain**.
2. Tekan **2. Mulai overlay**. Ikon ♞ kuning muncul di layar; ketuk untuk membuka panel.
3. **Rekam video**: ketuk **Rekam ●** lalu izinkan tangkap layar. Ketuk **Rekam ■** untuk berhenti.
4. **Saran langkah**: buka aplikasi catur → **Kalibrasi** → seret dari sudut kiri-atas ke kanan-bawah
   papan → pilih **Saya: Putih/Hitam** → **Auto ▶**. Posisi di layar harus sama dengan posisi di
   aplikasi (partai baru = posisi awal; partai berjalan: isi FEN di layar utama).
5. Letakkan panel di luar area papan agar tidak menutupi bidak. Panel dan panah ikut terekam di video.

## Keterbatasan
- Deteksi otomatis berbasis perubahan visual: animasi, premove sangat cepat, atau tema papan
  berefek berlebihan bisa membuat langkah terlewat. Pakai **Undo** atau ketuk langkah manual.
  Matikan **Panah** untuk deteksi paling stabil.
- Promosi pada deteksi otomatis diasumsikan ke menteri.
- Orientasi layar dianggap tetap (potret). Kalibrasi ulang bila layar diputar.
- Video belum menyertakan suara (Android tidak mengizinkan merekam audio sistem dengan cara ini).
- Stockfish hanya dibundel untuk arm64-v8a (hampir semua HP Android modern).

## Build
GitHub Actions membangun semuanya otomatis pada setiap push ke `main`
(**Actions → Build APK → artifact `catur-overlay-apk`**):
1. Uji mesin Java (perft + taktik).
2. Kompilasi Stockfish native x86-64 dan uji pembungkus UCI dengan mesin sungguhan.
3. Kompilasi Stockfish untuk Android arm64 dengan NDK, disalin ke `jniLibs/arm64-v8a/libstockfish.so`.
4. Build APK dan pastikan `libstockfish.so` ada di dalamnya.

Rilis permanen: `git tag v1.1.0 && git push origin v1.1.0` → APK terlampir di **Releases**.

Build lokal tanpa Stockfish (memakai mesin Java cadangan): `gradle :app:assembleDebug`.

## Struktur
```
app/src/main/java/com/catur/overlay/
  chess/   Position (aturan), Engine (mesin Java cadangan), UciEngine (Stockfish via UCI),
           Insight (penjelasan), Game (riwayat langkah), MoveDetector (deteksi langkah dari layar)
  OverlayService.kt   overlay, tangkap layar, deteksi, analisis
  ScreenRecorder.kt   perekam layar → MP4
  Views.kt            papan mini, panah, kalibrasi
  MainActivity.kt     izin, mulai/stop, FEN
tests/                PerftTest, UciTest, fake_uci.py
```
