# Desain Virtual Copies Doppelganger

**Pembuktian runtime dimulai dalam companion mandiri.** Integrasi Doppelganger bergantung pada hasil perangkat dan aplikasi target. [Riset dan evaluasi sumber](virtual-copies-research.md)

## Hasil yang dituju

Pengguna memilih aplikasi dari Personal Profile, membuat beberapa salinan bernama, membuka sesi yang dipilih, dan menghapus satu salinan tanpa mengganggu yang lain. Setiap salinan mulai dengan data kosong dan menyimpan sesinya setelah reboot. APK tetap membawa package name dan tanda tangan asli. Prototipe membuktikan tiga salinan dari satu APK. Pengujian awal mencakup satu Activity foreground pada satu waktu. Dukungan proses background, notifikasi, dan penggunaan serentak membutuhkan pengujian sendiri.

Setup boleh memakai grant ADB sekali jika runtime terbukti membutuhkan izin tertentu. Operasi harian berjalan dengan ADB terputus, tanpa Shizuku, root, atau profil tambahan. AVF memberi contoh pemisahan ID, data, dan lifecycle instance. Microdroid pada jalur yang diperiksa belum mendukung Activity Android biasa.

## Tahapan desain

Mulai pembuktian pada AVD lokal. Gunakan [build plan emulator](virtual-copies-build-plan.md) sebelum validasi firmware POCO.

| Tahap | Isi | Bukti untuk lanjut |
| --- | --- | --- |
| **G0 · Pilih kandidat** | Catat versi runtime, asal artefak, izin penggunaan, dukungan Android 16 arm64, dan daftar izin serta dependensi. Pilih satu aplikasi representatif dan periksa apakah paketnya memerlukan split, library native, atau penyedia login. | Build evaluasi resmi yang bisa diuji dengan fixture dan baseline host `targetSdk 36`. Dokumen vendor sendiri cukup untuk memilih kandidat uji, belum untuk menandai perangkat sebagai didukung. |
| **G1 · Jalankan Activity** | Companion mandiri menjalankan APK uji milik sendiri. Mulai dengan izin biasa. Jika operasi yang teridentifikasi butuh grant, uji kasus yang sama sebelum dan sesudah grant. | Ketukan **Buka** menampilkan Activity asli milik fixture. Input, kembali, dan buka ulang berhasil pada POCO stock. Verifikasi launch setelah reboot tanpa ADB terhubung. Catat firmware, SDK, ABI, page size, versi dan hash build runtime, serta grant yang dipakai. |
| **G2 · Buktikan lifecycle dan data** | Satu instalasi asli dan tiga salinan memakai artefak identik. Prototipe memakai penyimpanan, mekanisme launch, dan lifecycle runtime yang sebenarnya. | Empat nilai berbeda tetap benar sesudah tutup, buka ulang, penghentian proses companion, dan reboot. Hapus hanya B, verifikasi A, C, dan instalasi asli utuh, lalu buat B baru dan amati data kosong. Lulus juga skenario kegagalan di bawah. |
| **G3 · Uji aplikasi target** | Jalankan satu aplikasi target menggunakan APK utuh dan akun uji. Periksa Activity utama, alur login, ganti sesi, dan persistensi. Uji ancaman lintas UID atau penyimpanan sesuai batas eksekusi kandidat. | Fitur yang dibutuhkan tersedia pada versi aplikasi dan firmware tersebut. Rilis di luar fixture bergantung pada bukti bahwa guest tidak memperoleh akses ke data salinan lain, kontrol, atau izin yang tidak disetujui. |
| **G4 · Integrasi Doppelganger** | Tambah layar, konfigurasi companion dan hasil operasi di APK utama. Uji jalur foreground melalui UI sebenarnya. | Jalur normal dan jalur gagal lolos, termasuk pengguna menolak setup, companion hilang, dan pemulihan delete. Regresi Work Profile yang relevan lolos menggunakan fixture pada perangkat uji atau emulator. [Pengujian proyek](testing.md) |

Jika G0 tidak menghasilkan kandidat yang bisa diuji, keputusan tetap pada evaluasi runtime. Jika G1 atau G2 gagal, catat langkah yang gagal beserta buktinya sebelum menentukan apakah kandidat layak diperbaiki. Uji aplikasi target mendahului integrasi UI sehingga dukungan paket dan login bisa menentukan scope rilis.

## Alur pengguna

1. **Set up Virtual Copies** memasang companion melalui installer Android dan menampilkan status kesiapan. Bila runtime terbukti membutuhkan grant, layar menyebut permission dan kegunaannya. Pengguna dapat kembali dari setup yang dibatalkan.
2. **Tambah salinan** menampilkan aplikasi terpasang di Personal Profile yang kompatibilitasnya sudah tercatat. Pengguna memilih aplikasi dan memberi nama. Prototipe memakai file picker di companion untuk satu APK fixture yang telah disetujui.
3. Daftar dikelompokkan menurut aplikasi dan menampilkan status yang dikonfirmasi runtime. **Buka**, **Ubah nama**, dan **Hapus** berlaku untuk satu salinan. **Stop** baru ditampilkan jika runtime bisa menghentikan proses target tanpa menghentikan sesi lain. Jika perangkat hanya bisa menutup Activity, gunakan label **Tutup**.
4. **Hapus salinan** meminta konfirmasi dengan nama salinan dan menyebut bahwa data sesi akan hilang. Saat status belum bisa dibaca, tampilkan **Tidak tersedia** dan tawarkan penyambungan ulang dengan data terakhir yang diketahui. Jika sistem menyatakan companion telah dihapus, jelaskan bahwa salinan tersimpan di aplikasi pendamping dan tawarkan setup ulang.

Tampilan saat satu salinan sedang dihapus.

~~~text
Virtual Copies                                  + Tambah salinan

Aplikasi contoh
  Utama          Siap             Buka     ⋮
  Akun kedua     Siap             Buka     ⋮
  Cadangan       Menghapus                  …

⋮  Ubah nama · Hapus
~~~

## Arsitektur dan batas keamanan

~~~mermaid
flowchart LR
    MAIN["Doppelganger Personal UI"] --> WP["Controller Work Profile yang ada"]
    MAIN --> VC["Klien Virtual Copies"]
    VC <-->|"Kontrol lokal terautentikasi"| COMP["Companion dengan UID sendiri"]
    PICK["Pemilih aplikasi atau file"] -->|"Artefak APK terverifikasi"| COMP
    COMP --> DB["Metadata, APK, dan jurnal operasi"]
    COMP --> ENG["Runtime aplikasi"]
    ENG --> A["Data sesi A"]
    ENG --> B["Data sesi B"]
    ENG --> C["Data sesi C"]
~~~

- **Doppelganger** menyajikan UI dan menyimpan cache daftar untuk ditampilkan saat terputus. Companion menjadi sumber kebenaran operasi dan catatan salinan. Backend prototipe dibangun terpisah sehingga repositori Doppelganger tetap menggunakan `:app` tunggal.
- **IPC Personal** memakai komponen eksplisit dan payload bertipe, dengan verifikasi UID, package name, dan sertifikat yang diharapkan pada endpoint. Klien memverifikasi companion sebelum mengikat koneksi. Companion hanya menerima perintah dari identitas controller yang diizinkan. Untuk **Buka**, companion menerbitkan `IntentSender` eksplisit sekali pakai dengan target dan UUID tetap. Controller menggunakannya dari Activity yang terlihat dengan aturan peluncuran Android 16. Token ini hanya berlaku pada jalur Personal. [Pembatasan launch Activity](https://developer.android.com/guide/components/activities/secure-bal)
- **Otoritas Work Profile** tetap pada komponen yang ada. Bridge tetap membawa package name tervalidasi, `CloneAgentService` tetap memakai permission signature dan pemeriksaan UID di AIDL, dan `ApkProvider` tetap read-only untuk `/exports/`. Companion tidak memegang permission Work Profile atau kemampuan untuk meneruskan aksi guest ke controller. [Controller](../app/src/main/kotlin/com/doppelganger/clone/sandbox/SandboxController.kt) · [Service](../app/src/main/kotlin/com/doppelganger/clone/sandbox/CloneAgentService.kt) · [ApkProvider](../app/src/main/kotlin/com/doppelganger/clone/provider/ApkProvider.kt)
- **Guest dan grant ADB.** Pada prototipe, engine dan fixture dapat berbagi UID companion. Ini cukup untuk menguji pemisahan sesi untuk fixture yang kooperatif. Kontrol file per folder tidak mencegah kode dengan UID yang sama membaca folder lain. Grant diterapkan pada package companion hanya jika operasi spesifik mengharuskannya. Catat dampak grant pada guest, hapus grant yang tidak diperlukan, dan verifikasi hasil sesudah reboot tanpa shell aktif. Hilangnya grant menonaktifkan operasi yang membutuhkannya. Metadata dan data sesi tetap tersedia untuk pemulihan. [Android app sandbox](https://source.android.com/docs/security/app-sandbox)
- **Batas eksekusi untuk rilis.** Jika runtime hanya menyediakan pemisahan logis dalam satu UID, hasilnya cukup untuk fixture internal. Rilis yang memuat guest pihak ketiga perlu isolasi teruji dari data kontrol dan antarsalinan. Bila kandidat memerlukan satu UID per salinan, evaluasi APK runner dengan application ID tersendiri sebagai varian desain. APK guest tetap utuh. Varian tersebut perlu membuktikan pairing, persetujuan instalasi per runner, lifecycle, penghapusan, dan kelayakan UX sebelum dipilih. [UID dan sandbox Android](https://source.android.com/docs/security/app-sandbox) · [Application ID](https://developer.android.com/build/configure-app-module#application-id)

## Model data dan logika operasi

| Data | Identitas dan aturan |
| --- | --- |
| **Artefak** | Package name, sertifikat signer yang diverifikasi, version code, dan digest base serta setiap split yang diperlukan. Semua file disimpan privat dan read-only saat akan dimuat. Salinan menggunakan versi yang dipilih saat dibuat. Update aplikasi asli tidak memigrasikan salinan secara otomatis. |
| **Salinan** | UUID tetap, nama tampilan, referensi artefak, ID instance runtime yang stabil, dan status terakhir yang terkonfirmasi. Nama tampilan bisa diubah tanpa mengganti identitas atau data. Pemetaan UUID ke penyimpanan berasal dari runtime. |
| **Operasi** | ID permintaan, UUID, jenis operasi, fase terakhir, dan hasil. Simpan sebelum efek samping. ID permintaan yang sama mengembalikan operasi yang sama. Jika backend runtime menerima ID sendiri, hubungan ke UUID dicatat dan dipakai untuk pemulihan. |
| **Instalasi companion** | ID instalasi yang berbeda pada instalasi baru, versi kontrak IPC, dan kemampuan yang teruji. Kecualikan data sesi, metadata, dan ID ini dari pemulihan backup otomatis untuk prototipe. Saat ID berubah, klien membaca ulang daftar dari sumber yang baru dan memperlakukan daftar lama sebagai riwayat. |

- **Impor** mengambil snapshot base dan split yang dibutuhkan, lalu memverifikasi isi dan signer setiap APK sebelum dimuat. Tolak paket yang berubah saat disalin, split yang hilang, atau campuran versi/signer. Fixture harus cocok dengan digest dan signer yang disetujui. Publikasikan artefak ke katalog setelah staging lengkap. Bersihkan staging yang tidak selesai saat pemulihan. [Verifikasi tanda tangan](https://developer.android.com/tools/apksigner) · [Dynamic code loading](https://developer.android.com/about/versions/14/behavior-changes-14#safer-dynamic-code-loading) · [Split APK](https://developer.android.com/guide/app-bundle#considerations)
- **Buat** mencatat permintaan dan UUID dalam satu transaksi. Panggil engine dengan identitas instance stabil. Tampilkan **Siap** begitu instance dan data awal tersedia. Ulangan setelah putus Binder membaca operasi yang sama. Jika engine sudah membuat instance tetapi hasilnya belum tersimpan, cari instance dengan ID yang sama sebelum mencoba ulang.
- **Buka** dari Activity foreground menolak UUID yang sedang dibuat atau dihapus. Tampilkan **Membuka** hingga runtime mengonfirmasi lifecycle Activity guest. Ketukan yang diterima Binder hanya berarti permintaan diterima. Saat launch gagal, tampilkan alasan dan tetap simpan data sesi.
- **Hapus** mengambil giliran eksklusif untuk UUID itu. Tandai **Menghapus**, blokir launch baru, dan pastikan launch yang sudah berjalan selesai atau dibatalkan sebelum meminta penghentian dan penghapusan. Jika proses atau data instance belum dapat dipastikan sudah hilang, simpan operasi untuk direkonsiliasi. Hapus baris aktif setelah engine mengonfirmasi keduanya. Buang artefak bersama ketika tidak ada salinan, impor, atau operasi aktif yang masih mereferensikannya.
- **Pulihkan** memeriksa operasi yang belum selesai menggunakan ID stabil dan status engine saat start atau sambung ulang. Bedakan instance yang dikonfirmasi tidak ada dari instance yang statusnya belum diketahui. Jika runtime tidak dapat memberikan bukti yang diperlukan, pertahankan catatan dan tampilkan **Tidak tersedia**. Respons terlambat dari operasi lama tidak dapat mengubah fase operasi yang lebih baru. Permintaan **Buka** memerlukan ketukan saat Activity terlihat.

## Review dan evaluasi desain

| Risiko yang diuji | Hasil yang harus terlihat | Putusan saat ini |
| --- | --- | --- |
| Demo membuka instalasi asli atau Activity pengganti | Fixture menampilkan input dan hasil eksperimen yang berbeda di asli, A, B, C. Device package inventory mencatat hanya instalasi asli fixture di Personal Profile. | Uji dirancang. Belum ada build runtime yang lulus. |
| Grant hanya bekerja selama sesi ADB | Jalankan pengujian sebelum dan sesudah grant yang spesifik. Buka lagi setelah reboot dengan ADB terputus dan uji kondisi grant tidak tersedia sambil mempertahankan data. | Asumsi grant bisa diuji. Izin runtime belum teridentifikasi. |
| Proses mati setelah create di engine dan sebelum konfirmasi | Sesudah sambung ulang, UUID yang sama menuju satu instance. Tidak ada salinan duplikat untuk ID permintaan yang sama. | Bergantung pada kemampuan engine untuk mencari ulang instance stabil. |
| Delete B terputus, bersamaan dengan Open B atau Create C | Open B ditolak saat delete aktif. Setelah rekonsiliasi, B hilang atau statusnya jelas belum selesai. A, C, APK bersama, dan asli tetap bisa dibuka. | Desain memerlukan konfirmasi per instance dan pengujian interupsi nyata. |
| APK split rusak atau aplikasi asli berubah saat impor | Impor gagal sebelum guest dimuat. Artefak yang sudah dipakai oleh salinan lain tetap dapat dibuka. | Kontrak impor ditentukan. Alur katalog diputuskan sesuai aplikasi target. |
| Companion dicopot, dipasang ulang, atau memiliki tanda tangan berbeda | Companion yang tidak cocok ditolak. Instalasi sah yang baru dimulai dengan daftar baru. Cache lama tidak dijadikan target operasi. | Perlu uji instalasi ulang dan verifikasi UID serta sertifikat sebelum binding. |
| Guest menyentuh data sesi lain, kontrol, atau izin tambahan | Fixture pengujian batas diberi akses sesuai model runner. Pembacaan dan penulisan lintas batas ditolak, demikian juga aksi ke Work Profile. | P0 untuk rilis. Companion dengan UID bersama saja belum cukup. |
| Runtime berganti versi atau firmware diperbarui | Ulangi G1–G3 dan bandingkan stabilitas launch, waktu startup, penggunaan memori, serta pertambahan storage dari satu ke tiga salinan. | Catat dukungan per kombinasi build, firmware, dan versi APK. Batas performa dipilih setelah pengukuran. |

**Desain siap diuji dalam companion mandiri dengan fixture.** Integrasi dan rilis masih bergantung pada bukti kandidat, persistensi dan penghapusan per salinan, kompatibilitas aplikasi target, dan batas akses guest. Desain ini belum dijalankan di perangkat.
