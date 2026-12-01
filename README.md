# ♞ Catur Overlay

Papan analisis catur melayang untuk Android, bertenaga **Stockfish asli**: gerakkan bidak langsung
di papan, lihat **langkah terbaik** (panah hijau), 3 variasi terbaik, evaluasi, penjelasan posisi
dalam bahasa Indonesia, dan **rekam layar menjadi video MP4**.

> **Fair play.** Gunakan untuk analisis, latihan, dan mengulas partai sendiri.
> Jangan dipakai pada partai online berperingkat atau turnamen: itu melanggar aturan chess.com,
> lichess, dan situs lain, dan akun bisa diblokir.

## Fitur
- **Papan analisis interaktif**: seret bidak ke kotak tujuan, atau ketuk bidak lalu kotak tujuan.
  Titik hijau menandai langkah legal bidak yang dipilih (cincin = menangkap). Hanya langkah legal
  yang diterima, termasuk rokade, en passant, dan **promosi** (pilih menteri/benteng/gajah/kuda).
- **Tanpa kalibrasi** dan tanpa membaca layar aplikasi lain, jadi tidak ada langkah yang terlewat.
- **Stockfish 19** dikompilasi untuk Android arm64 langsung di GitHub Actions dan dijalankan lewat
  protokol UCI (multi-thread, NNUE, 3 variasi/MultiPV). Bila Stockfish tidak bisa jalan
  (mis. HP 32-bit), aplikasi otomatis memakai mesin Java cadangan yang lebih lemah.
- **Rekam layar → video MP4** (H.264). Tombol **Rekam ●** di panel overlay. Video tersimpan di galeri:
  `Movies/CaturOverlay` (Android 10+) atau `Android/data/com.catur.overlay/files/Movies/CaturOverlay`.
- **Penjelasan**: fase permainan, nama pembukaan, bidak terancam, keselamatan raja, bidak lolos,
  peluang menang, dan saran strategi.
- Undo, reset, putar papan, atur posisi dari FEN, atur waktu analisis (1 / 2 / 5 detik).

## Cara pakai
1. Pasang APK, buka aplikasi, tekan **1. Izinkan tampil di atas aplikasi lain**.
2. Tekan **2. Mulai overlay**. Ikon ♞ kuning muncul di layar; ketuk untuk membuka papan analisis.
3. Seret bidak untuk melangkah. Stockfish langsung menganalisis posisi baru untuk pihak yang jalan.
   Gunakan **Undo** untuk mundur, **Reset** untuk posisi awal, **Putar** untuk membalik papan.
4. **Rekam video**: ketuk **Rekam ●** lalu izinkan tangkap layar. Ketuk **Rekam ■** untuk berhenti.
5. Pindahkan panel dengan menyeret judulnya. Panel ikut terekam di video.

## Keterbatasan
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
           Insight (penjelasan), Game (riwayat langkah)
  OverlayService.kt   overlay, papan analisis, analisis, perekam
  ScreenRecorder.kt   perekam layar → MP4
  Views.kt            papan interaktif (seret bidak, titik langkah legal, promosi)
  MainActivity.kt     izin, mulai/stop, FEN
tests/                PerftTest, UciTest, fake_uci.py
```
