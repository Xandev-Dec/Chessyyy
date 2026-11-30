# ♞ Catur Overlay

Aplikasi Android berupa **overlay catur melayang**: merekam langkah, menampilkan **langkah terbaik**
(panah hijau di atas papan asli) dan menjelaskan posisi: fase permainan, nama pembukaan, bidak
yang terancam, keselamatan raja, bidak lolos, peluang menang, dan saran strategi.

> **Fair play.** Gunakan untuk analisis, latihan, melawan bot, dan mengulas partai sendiri.
> Jangan dipakai pada partai online berperingkat atau turnamen: itu melanggar aturan chess.com,
> lichess, dan situs lain, dan akun bisa diblokir.

## Fitur
- **Overlay melayang**: ikon ♞ yang bisa digeser, membuka panel dengan papan mini, 3 langkah terbaik
  (multi-PV), evaluasi, kedalaman, dan penjelasan dalam bahasa Indonesia.
- **Panah langkah terbaik** digambar langsung di atas papan aplikasi catur apa pun.
- **Rekam otomatis**: membaca layar (MediaProjection), mendeteksi langkah dari perubahan tiap kotak
  papan, dan merekamnya sebagai partai. Tanpa perlu mengenali jenis bidak: posisi sebelumnya diketahui,
  jadi cukup mencocokkan langkah legal dengan kotak yang berubah.
- **Rekam manual**: ketuk dua kotak di papan mini.
- **PGN**: partai disimpan otomatis saat selesai / direset / overlay ditutup
  (`Android/data/com.catur.overlay/files/games/`) dan bisa dibagikan dari layar utama.
- **Undo, balik papan (main hitam), atur posisi dari FEN, atur waktu analisis (0.5s / 1.5s / 4s).**
- **Mesin sendiri** (Java murni, tanpa internet): aturan catur lengkap (rokade, en passant, promosi,
  remis), alpha-beta + quiescence + iterative deepening. Tervalidasi dengan perft.

## Cara pakai
1. Pasang APK, buka aplikasi, tekan **1. Izinkan tampil di atas aplikasi lain**.
2. Tekan **2. Mulai overlay**. Ikon ♞ kuning muncul di layar.
3. Buka aplikasi catur Anda. Ketuk ♞ → **Kalibrasi** → seret kotak dari sudut kiri-atas ke
   kanan-bawah papan. Garis merah muda menunjukkan grid yang dibaca.
4. (Opsional) **Saya: Putih/Hitam** sesuai sisi Anda.
5. **Auto ▶** → izinkan tangkap layar. Posisi di layar harus sama dengan posisi di aplikasi
   (partai baru = posisi awal; partai berjalan: isi FEN di layar utama).
6. Letakkan panel di luar area papan agar tidak menutupi bidak.

## Keterbatasan
- Deteksi otomatis berbasis perubahan visual: animasi, premove sangat cepat, atau tema papan
  dengan efek berlebihan bisa membuat langkah terlewat. Pakai **Undo** atau ketuk langkah manual
  untuk memperbaiki. Matikan **Panah** bila ingin deteksi paling stabil.
- Promosi pada deteksi otomatis diasumsikan ke menteri.
- Orientasi layar dianggap tetap (potret). Kalibrasi ulang bila layar diputar.
- Kekuatan mesin kira-kira level klub (cukup untuk saran dan analisis, bukan setara Stockfish).
  Mesin UCI eksternal bisa ditambahkan di `Engine.java`.

## Build
GitHub Actions membangun APK otomatis pada setiap push ke `main`:
**Actions → Build APK → artifact `catur-overlay-apk`**.
Untuk rilis, buat tag, misalnya `git tag v1.0.0 && git push origin v1.0.0`: APK terlampir di **Releases**.

Build lokal (JDK 17 + Android SDK 34):
```
gradle :app:assembleDebug
```

Uji mesin tanpa Android:
```
javac -d /tmp/out app/src/main/java/com/catur/overlay/chess/*.java tests/PerftTest.java && java -cp /tmp/out PerftTest
```

## Struktur
```
app/src/main/java/com/catur/overlay/
  chess/   Position (aturan), Engine (pencarian), Insight (penjelasan),
           Game (rekam + PGN), MoveDetector (deteksi langkah dari layar)
  OverlayService.kt   overlay, tangkap layar, analisis
  Views.kt            papan mini, panah, kalibrasi
  MainActivity.kt     izin, mulai/stop, FEN, bagikan PGN
```
