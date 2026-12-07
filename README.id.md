<div align="center">

# StudyOnTV · Tablet / Ponsel / Android TV

### Belajar Dulu, Nonton TV Setelahnya · Kontrol Orang Tua & Pembatas Waktu Layar Anak

**Learn first. Watch later.** · Aplikasi **kontrol orang tua Android TV / Google TV**, tablet, dan ponsel untuk **batasi waktu layar anak** dengan **kuis offline** dan **flashcard pengulangan berkala**—tanpa server cloud atau langganan.

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/Website-Live%20Demo-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/en/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Personal%20Use%20Only-orange?style=for-the-badge)](./LICENSE)

</div>

---

[简体中文](./README.md) · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · [日本語](./README.ja.md) · [한국어](./README.ko.md) · [Español](./README.es.md) · [Français](./README.fr.md) · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · **Bahasa Indonesia**

---

## Unduh & Instalasi

Pilih edisi sesuai perangkat keluarga Anda (semuanya berbagi format bank soal dan aturan yang sama):

- [**Unduh Rilis Terbaru di GitHub Releases**](https://github.com/chadyi/StudyOnTV/releases/latest) — berisi APK **Mobile / Tablet**, APK **Android TV / Google TV**, **Aplikasi Orang Tua (Parent App)**, serta **Edisi Privasi Lokal (`Local-Only`)** tanpa koneksi internet keluar.

**Cara memasang:**
- **Ponsel / Tablet Anak**: Unduh dan instal APK edisi Mobile/Tablet langsung di perangkat anak.
- **Android TV / Google TV / TV Box**: Pasang **Aplikasi Orang Tua** di ponsel Android Anda untuk menemukan TV di Wi-Fi yang sama dan memasang APK + mengatur izin secara nirkabel via ADB—atau instal langsung melalui USB / ADB dari komputer.
- **Orang Tua pengguna iPhone / PC**: Tidak perlu memasang aplikasi khusus; cukup pindai kode QR atau buka alamat panel admin LAN melalui browser.

Saat pertama kali dibuka, buat kata sandi admin dan aktifkan izin sesuai kebutuhan (atau mulai dengan mode **Kuis & Flashcard Saja** tanpa izin tambahan). Untuk memperbarui versi, instal APK baru langsung di atas versi lama tanpa menghapus aplikasi.

👉 **[Panduan Instalasi Lengkap → docs/install.md](./docs/install.md)**

---

## Fitur Utama

StudyOnTV menerapkan konsep **belajar dulu baru nonton TV**: anak menyelesaikan tugas belajar atau kuis offline terlebih dahulu untuk membuka kuota waktu layar. Saat waktu habis, layar belajar muncul kembali secara otomatis.

- **Beragam Tipe Soal & Kuis Offline**: Pilihan tunggal, pilihan ganda, benar/salah, isian singkat, dan soal esai/subjektif. Mendukung rumus matematika **LaTeX offline** (KaTeX terintegrasi).
- **Input Fleksibel**: Mendukung papan ketik, input suara sistem, tulisan tangan di layar (tablet/ponsel), serta navigasi **remote control Android TV** yang ramah D-pad.
- **Flashcard Pengulangan Berkala (Spaced Repetition)**: Penjadwalan tinjauan berbasis kurva memori (*Again / Hard / Good / Easy*) yang memprioritaskan materi jatuh tempo dan menyimpan progres meski perangkat dimatikan.
- **Kolam Latihan Tambahan (Wrong-Question Pool)**: Soal yang dijawab salah otomatis masuk daftar latihan tambahan sesuai ambang batas yang dapat dikonfigurasi, dan berkurang saat dijawab benar.
- **Aturan Waktu Layar Fleksibel**: Batasi waktu layar anak berdasarkan kuota harian, jumlah ronde berhadiah, hadiah per tingkat kesulitan (1–5 bintang), serta jadwal jam belajar atau jam diizinkan (termasuk jadwal lintas tengah malam).
- **Penilaian Esai & Opsi AI**: Soal subjektif dapat dinilai langsung oleh orang tua atau menggunakan endpoint AI kompatibel OpenAI (DeepSeek, Qwen, Ollama lokal di LAN, dll.) jika diaktifkan.
- **Edisi Privasi Lokal (`Local-Only`)**: Tersedia varian build `-PlocalOnly=true` yang memblokir seluruh permintaan internet keluar (pembaruan daring, bank soal daring, AI cloud, dll.) sehingga seluruh data anak tetap 100% berada di jaringan rumah.
- **Panel Admin LAN & Aplikasi Orang Tua**: Perangkat anak menjalankan panel admin HTTP lokal yang dilindungi kata sandi dan autentikasi API—orang tua dapat mengelola soal, aturan, penilaian, dan log belajar dari ponsel atau komputer dalam jaringan Wi-Fi yang sama.
- **12 Bahasa Bawaan**: Mengikuti bahasa sistem secara otomatis di TV, tablet/ponsel, aplikasi orang tua, dan panel web (Bahasa Indonesia, Inggris, Mandarin, Jepang, Korea, Vietnam, Spanyol, Prancis, Jerman, Rusia, Thai) dengan pilihan ganti manual di Pengaturan.

[Aturan Permainan](./docs/gameplay.md) · [API Bank Soal & Penilaian](./docs/ai-api.md) · [Contoh Bank Soal](./data/banks/open-play.json) · [Referensi Format Soal](./docs/question-format.md)

---

## Tangkapan Layar

<div align="center">

<img src="./docs/screenshots/id/tablet-hub.png" width="780" alt="Pusat Belajar Mandiri Tablet"><br><sub>Pusat Belajar Mandiri · Tinjauan memori, latihan soal salah, flashcard, dan kuis</sub><br><br>
<img src="./docs/screenshots/id/tablet-quiz.png" width="780" alt="Kuis Tablet"><br><sub>Kuis Tablet · Rumus LaTeX offline, suara, dan teks</sub><br><br>
<img src="./docs/screenshots/id/tablet-handwriting.png" width="780" alt="Tulisan Tangan Tablet"><br><sub>Tulisan Tangan di Layar · Nilai oleh orang tua atau AI</sub><br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/id/phone-quiz.png" width="240" alt="Kuis Ponsel"><br><sub>Kuis Ponsel</sub></td>
<td align="center"><img src="./docs/screenshots/id/parent-home.png" width="240" alt="Beranda Orang Tua"><br><sub>Beranda Orang Tua &amp; Buka Kunci Cepat</sub></td>
<td align="center"><img src="./docs/screenshots/id/parent-review.png" width="240" alt="Penilaian Orang Tua"><br><sub>Penilaian Orang Tua &amp; AI</sub></td>
</tr></table>
<br>
<table><tr>
<td align="center"><img src="./docs/screenshots/id/parent-wrongbook.png" width="240" alt="Bank Soal Salah"><br><sub>Kolam Soal Salah</sub></td>
<td align="center"><img src="./docs/screenshots/id/parent-ai-generate.png" width="240" alt="Pembuat Soal AI"><br><sub>Pembuat Soal AI</sub></td>
<td align="center"><img src="./docs/screenshots/id/parent-log.png" width="240" alt="Analitik Belajar"><br><sub>Analitik Belajar</sub></td>
</tr></table>
<br>
<img src="./docs/screenshots/id/parent-desktop.png" width="780" alt="Dasbor Orang Tua Desktop"><br><sub>Dasbor Orang Tua Desktop · Aturan, bank soal, penilaian, dan analitik</sub><br><br>
<img src="./docs/screenshots/id/tv-quiz.png" width="780" alt="Kuis Android TV"><br><sub>Kuis Android TV · Navigasi remote D-pad dan pembacaan suara</sub><br><br>
<img src="./docs/screenshots/id/tv-flashcard.png" width="780" alt="Flashcard Pengulangan Berkala TV"><br><sub>Flashcard Pengulangan Berkala di Android TV</sub>

</div>

---

## Pertanyaan Umum (FAQ)

**T: Apakah data keluarga diunggah ke server cloud?**
J: Tidak. Semua bank soal, jadwal, dan catatan belajar disimpan secara lokal di SQLite perangkat. Pada edisi privasi **Local-Only** (`-PlocalOnly=true`), semua koneksi internet keluar diblokir sepenuhnya.

**T: Perangkat apa saja yang didukung?**
J: Android 5.0+ di Android TV, Google TV, TV Box, tablet, dan ponsel Android (tidak mendukung Samsung Tizen dan LG webOS).

**T: Apakah Aplikasi Orang Tua meminta izin sensitif?**
J: Tidak. Manifesnya hanya meminta `INTERNET` dan `ACCESS_NETWORK_STATE`—tanpa aksesibilitas, overlay, atau layanan latar belakang.

**T: Bagaimana cara memindahkan bank soal ke TV baru?**
J: Ekspor cadangan JSON di menu **Pengaturan → Perangkat** pada panel orang tua, lalu impor di perangkat baru.

👉 **[Baca FAQ Lengkap di Situs Resmi StudyOnTV](https://chadyi.github.io/StudyOnTV/en/faq/)**

---

## Lisensi

Kode sumber tersedia untuk penggunaan rumah tangga pribadi dan non-komersial sesuai ketentuan [LICENSE](./LICENSE). Proyek ini tidak menggunakan lisensi MIT. Komponen pihak ketiga tetap mengikuti lisensi masing-masing; lihat [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
