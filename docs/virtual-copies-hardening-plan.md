# Rencana perbaikan Virtual Copies sebelum tahap 5

Tujuan tahap ini adalah memperbaiki empat temuan review sebelum menambah layar Virtual Copies ke Doppelganger. Cakupan kerja berada di proyek lab dan emulator API 36. Gunakan AVD disposable untuk menguji kombinasi build yang salah, pemasangan ulang, dan penghapusan. AVD fixture dan OpenCalc yang sudah berisi hasil uji menjadi pembanding. [Baseline tahap 1–4](virtual-copies-build-plan.md)

## Urutan pengerjaan

| Urutan | Cakupan | Hasil yang diperlukan |
| --- | --- | --- |
| 0. Uji jalur reset Android | Verifikasi Clear storage di Settings dengan runner disposable. Uji pembatalan, proses mati, force-stop, reboot, pemasangan ulang, dan penerimaan bukti sistem. | Jalur reset dan pemulihan terbukti pada API 36. |
| 1. Identitas build dan protokol | Pisahkan package ID dan authority build kompatibilitas dari build fixture. Verifikasi identitas dan kontrak RPC sebelum status serta operasi. Migrasikan jurnal lama secara atomik bila pencocokan dapat diverifikasi. | Runner yang ada dengan build atau protokol salah tampil sebagai **Incompatible**. Paket yang diharapkan tetapi belum dipasang tampil sebagai **Runner missing**. Catatan lama tanpa bukti tampil sebagai **Needs verification**. |
| 2. Pemulihan slot dan retry | Pisahkan penugasan yang tersimpan dari status runner. Tambah rekonsiliasi ketika salah satu APK atau datanya hilang. Batasi retry otomatis dan tambahkan aksi pemulihan yang sesuai. | Keadaan bermasalah terlihat di UI dan dapat dipulihkan tanpa menghapus data secara diam-diam. |
| 3. Konfirmasi penghapusan | Jadikan journal companion sumber penugasan. Hubungkan jalur penghapusan ke hasil sistem yang terbukti pada langkah 0. | Slot bisa dipakai ulang setelah penghapusan terkonfirmasi. |
| 4. Uji gabungan | Jalankan ulang skenario fixture dan OpenCalc, lalu jalankan matriks kegagalan dan regresi Doppelganger. | Bukti rilis lab yang bisa ditelusuri per versi build dan AVD. |

Kode hardening dapat diuji di lokal. Penyelesaian langkah 0 dan uji gabungan fase 4 memerlukan AVD. Integrasi tahap 5 menunggu bukti Android.

## 1. Identitas build dan protokol

- Pertahankan namespace build fixture yang sudah diuji. Beri build OpenCalc namespace tersendiri untuk companion, runner, permission signature, dan authority. Turunkan nama paket dan authority dari konfigurasi yang sama agar manifest dan IPC selalu berpasangan. APK OpenCalc upstream tetap digunakan byte demi byte.
- Simpan target APK, digest, versi protokol, dan identitas runner pada penugasan salinan di companion. Cocokkan paket, signer, provider dan permission, serta metadata build dari Package Manager dengan kontrak RPC. Gunakan nama metode berversi agar runner lama menolak operasi bahkan bila paket berganti setelah pemeriksaan.
- Gate **Create**, **Open**, **Rename**, dan **Delete** sesuai identitas dan fase operasi. UI menampilkan **Siap** setelah penugasan cocok, runner menyatakan aset yang disetujui tersedia, dan tidak ada operasi yang memblokirnya. Konfirmasi ketersediaan ini dipakai untuk launch. Konfirmasi penghapusan memakai jalur sistem.
- Migrasikan jurnal lama secara atomik jika catatan berfase `READY`, UUID dan ID operasi cocok, serta artefak yang dipatok merupakan satu-satunya impor terverifikasi pada companion dan runner. Catatan lain tetap tersimpan dengan aksi terkunci sampai ada bukti tambahan. Build OpenCalc baru memakai penyimpanan baru dan menjalankan guest melalui runner. [Rekonsiliasi dan jurnal](../lab/virtual-copies/companion/src/main/kotlin/com/doppelganger/virtualcopies/companion/CopyController.kt) · [Deklarasi package visibility](https://developer.android.com/training/package-visibility/declaring)

## 2. Pemulihan slot

| Kondisi | Perilaku yang direncanakan |
| --- | --- |
| Runner sementara tidak merespons | Tampilkan **Tidak tersedia** dan **Coba lagi**. Simpan label, UUID, dan reservasi slot. |
| Runner yang cocok dipasang ulang atau sudah kosong, sementara jurnal masih punya penugasan | Tampilkan **Needs verification**. Sediakan **Reset data** untuk membuka Settings, dan **Forget record** untuk melepas entri UI setelah konfirmasi pengguna. Setelah reset terverifikasi, **Create copy** dapat membuat UUID baru. |
| Jurnal companion hilang, dengan atau tanpa metadata runner | Perlakukan runner yang sudah terpasang sebagai **Unlinked**. Pengguna melakukan Clear storage di Android Settings agar slot dapat digunakan kembali. |
| Respons runner menunjuk UUID, versi, atau digest berbeda | Tampilkan **Tidak kompatibel**. Pertahankan slot untuk pemeriksaan agar operasi lama tidak diarahkan ke sesi yang berbeda. |

Aksi **Forget record** menghapus label dari daftar dan mempertahankan reservasi jika reset masih berlangsung. Tampilkan slot yang bermasalah walaupun daftar salinan aktif kosong. **Create copy** memerlukan bukti reset untuk instalasi runner saat ini. Bukti dikonsumsi bersama penugasan baru dalam satu penulisan jurnal. Metadata kosong, paket terarsip, dan uninstall yang mempertahankan data tidak memenuhi syarat. [Status paket dengan data tersimpan](https://developer.android.com/reference/android/content/pm/PackageManager#MATCH_UNINSTALLED_PACKAGES)

## 3. Penghapusan yang terverifikasi

Android mendokumentasikan bahwa hasil `clearApplicationUserData()` menandakan permintaan reset diterima. Data penugasan saat ini berada dalam UID yang juga menjalankan guest. Karena itu, kosongnya metadata runner hanya dapat dipakai untuk diagnosis. [API clear data](https://developer.android.com/reference/android/app/ActivityManager#clearApplicationUserData()) · [Batas UID Android](https://source.android.com/docs/security/app-sandbox)

1. Companion menyimpan operasi reset dan identitas instalasi, lalu membuka halaman runner pada Android Settings. Pengguna memilih **Clear storage**. Protokol 2 mengeluarkan RPC reset dan companion tidak mengirim permintaan uninstall. Ini memungkinkan reset untuk runner yang telah dipasang melalui ADB tanpa izin baru. [Halaman detail paket](https://developer.android.com/reference/android/provider/Settings#ACTION_APPLICATION_DETAILS_SETTINGS)
2. Selama reset, **Open** diblokir. Companion mendaftarkan receiver untuk slot dan ID percobaan yang sedang dibuka di Settings. Android 13+ memakai `RECEIVER_NOT_EXPORTED`. AOSP mengirim broadcast terlindungi `ACTION_PACKAGE_DATA_CLEARED` setelah clear berhasil. Companion mencocokkan UID, identitas instalasi saat ini, dan ID percobaan dari receiver dengan jurnal. Peristiwa terkait restore, penghapusan paket biasa, dan hasil dari receiver percobaan lama diabaikan. [Kontrak broadcast](https://developer.android.com/reference/android/content/Intent#ACTION_PACKAGE_DATA_CLEARED) · [Callback AOSP](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/am/ActivityManagerService.java#3593)
3. Simpan bukti sistem di jurnal atomik. Satu bukti dapat dipakai satu kali untuk mengambil slot, setelah status runner juga kosong dan pemasangannya cocok. Catatan di fase `DELETING` dari protokol lama memerlukan verifikasi ulang. Paket hilang atau penggantian runner tidak memberi bukti reset.
4. **Cancel reset** mengembalikan salinan hanya jika penugasan sebelumnya masih utuh. Jika companion mati, receiver percobaan ikut hilang dan slot menunggu verifikasi. Pengguna dapat membuka Settings dan melakukan Clear storage lagi melalui percobaan baru. Companion hanya menyegarkan status dalam polling. [Registrasi receiver Android](https://developer.android.com/develop/background-work/background-tasks/broadcasts#context-registered-receivers)
5. Android melaporkan paket dan UID, sehingga broadcast bukan receipt yang menyertakan ID operasi aplikasi. Uji pengiriman terlambat dan pergantian instalasi pada API 36. Tinjau terpisah bila desain kelak kembali memakai PackageInstaller, karena dialog uninstall Android dapat membawa nama paket dan menjalankan aksi setelah penggantian eksternal. [Jalur persetujuan AOSP Android 16](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/pm/PackageInstallerService.java#1485)

## 4. Retry dan status

- Klasifikasikan hasil menjadi gangguan sementara, membutuhkan tindakan pengguna, tidak kompatibel, dan hasil sistem belum diketahui. Gunakan satu ID operasi untuk retry atas tindakan yang sama.
- Batasi polling foreground. Titik awal uji adalah interval 1, 2, 4, dan 8 detik. Setelah batas, tampilkan alasan dan aksi **Coba lagi**. Verifikasi interval terhadap latency yang terukur di AVD.
- Batasi waktu tunggu hasil per slot dan jumlah panggilan yang masih berjalan. Pisahkan IPC dari serialisasi penulisan jurnal agar satu Binder macet tidak menahan dashboard atau aksi pada slot lain. Abaikan hasil terlambat yang tidak lagi cocok dengan operasi aktif.
- Pisahkan pembacaan status dari pengiriman ulang operasi. **Retry create** memakai ID yang sama setelah identitas cocok. Reset menunggu bukti sistem atau aksi ulang pengguna di Settings. Timeout menjaga reservasi. [Polling dan retry](../lab/virtual-copies/companion/src/main/kotlin/com/doppelganger/virtualcopies/companion/CompanionActivity.kt)

## Matriks penerimaan

| Skenario | Syarat lulus |
| --- | --- |
| Build fixture dan OpenCalc tercampur, protokol lama, atau digest berbeda | Paket pada namespace lain tidak dipakai sebagai pengganti. Runner yang ditemukan dengan protokol atau digest salah tampil sebagai **Incompatible**. Operasi tidak diteruskan. Kedua AVD baseline masih berisi salinannya sendiri. |
| Jurnal lama valid atau belum dapat diverifikasi | Pasangan valid mempertahankan UUID, nama, dan data saat dipindahkan ke format baru. Catatan ambigu tetap tersimpan dengan aksi penugasan terkunci. |
| Runner hilang atau dipasang ulang | UI menyediakan tindakan pemulihan. Slot yang status datanya belum jelas tetap dijaga. Slot yang sudah dikonfirmasi bersih bisa dipakai lagi. |
| Jurnal companion hilang dan metadata runner kosong, tetapi data guest masih ada | Runner lama tampil sebagai slot belum terhubung. **Create** dan pengambilalihan diblokir sampai ada bukti reset atau provisioning yang aman. |
| Create diterima lalu companion mati | Reconcile mengonfirmasi satu penugasan untuk UUID dan ID operasi yang sama. |
| Reset B dibatalkan, berhasil, atau peristiwa sistem terlambat | Open B diblokir saat proses berjalan. Pembatalan menjaga data. Clear storage yang berhasil menghasilkan bukti sistem untuk instalasi B yang sama. |
| Runner B diganti dari luar companion sebelum hasil reset diterima | Instalasi B yang baru tidak memakai receipt untuk identitas lama. Companion tidak membuat dialog PackageInstaller yang dapat menghapus paket setelah diganti. |
| Proses mati biasa, force-stop, dan reboot sebelum atau sesudah Clear storage | Jurnal bertahan. Jika broadcast terlewat, slot tetap tertahan. Reset berulang lewat Settings menghasilkan bukti baru jika Android mengirimnya. |
| Runner terarsip atau dihapus dengan opsi simpan data | Slot tidak dinyatakan bersih. |
| Metadata runner kosong tetapi Android belum mengonfirmasi reset | Companion mempertahankan reservasi atau menampilkan slot sebagai **Unlinked**. |
| Runner gagal secara permanen, Binder putus, atau satu panggilan ke B macet | Retry otomatis berhenti sesuai batas. **Coba lagi** mempertahankan ID operasi. Dashboard dan operasi pada A maupun C tetap berjalan saat B macet. |
| Regresi nyata | Fixture asli dan ketiga salinan mempertahankan nilai yang diharapkan setelah reboot. OpenCalc asli dan ketiga salinan mempertahankan riwayat sendiri. Data salinan lain tetap utuh setelah operasi B. |

Tambahkan uji otomatis untuk klasifikasi status, migrasi jurnal, replay, dan hasil terlambat. Pakai AVD untuk membuktikan pairing, persetujuan Android, force-stop, reboot, dan pemisahan data. Catat build yang dipasang, SHA-256, UID, serta versi OS. Jalankan ulang suite Doppelganger dan jalur Work Profile yang relevan sebelum integrasi. [Strategi uji Doppelganger](testing.md) · [Hasil AVD saat ini](virtual-copies-build-plan.md#build-tahap-4)

**Gerbang tahap 5** adalah identitas build yang tervalidasi, pemulihan slot yang jelas, bukti penghapusan dan pemakaian ulang, serta hasil uji batas akses guest untuk cakupan APK yang didukung. Buktikan pembatasan akses ke data salinan lain, kontrol companion, dan Work Profile. Uji ini memakai emulator lokal. Validasi firmware POCO tetap terpisah. [Batas akses dalam desain](virtual-copies-design.md#arsitektur-dan-batas-keamanan)

## Hasil fase 1

- Companion lab v1.3 dan runner v1.1 memakai protokol 1. Pendamping fixture mempertahankan package ID lama. Build OpenCalc menggunakan namespace `com.doppelganger.virtualcopies.compat` dengan penyimpanan terpisah. Salinan OpenCalc dari build tahap 4 tetap berada pada instalasi lama. Sesi Stage 2 yang berjalan di UID companion tersedia pada build fixture saja.
- Build release menghasilkan dua companion dan enam runner. Android CLI, AAPT2, dan APK Signer memverifikasi package ID, authority, permission signature, digest guest di manifest runner, dan tanda tangan APK. Artefak release tersimpan di `lab/virtual-copies/build/phase1-artifacts/`.
- Lima tes Robolectric lulus pada masing-masing build. Cakupan meliputi runner hilang, protokol lama, digest manifest dan respons yang berbeda, aset hilang, penolakan operasi, aturan migrasi, dan baca tulis identitas jurnal. Lint companion dan runner slot A mencatat 0 error pada kedua build. Suite aplikasi utama lulus 36 tes. [Tes pairing dan jurnal](../lab/virtual-copies/companion/src/test/kotlin/com/doppelganger/virtualcopies/companion/RunnerPairingTest.kt)
- Uji upgrade nyata, pairing antarpaket, penggantian runner, dan pembacaan kembali data pada AVD API 36 masih tertunda. Saat verifikasi build baru, pemeriksaan SDK melaporkan akselerasi hypervisor tidak tersedia pada host Windows, dan percobaan boot dengan akselerasi dimatikan tidak menghasilkan perangkat ADB yang online. Usulan uninstall melalui PackageInstaller pada fase 1 belum diuji. [Akselerasi Android Emulator di Windows](https://developer.android.com/studio/run/emulator-acceleration#vm-windows)

## Hasil hardening protokol 2

- Build lab menghasilkan companion v1.4 dan runner v1.2 untuk fixture dan OpenCalc. Android CLI, AAPT2, dan APK Signer memverifikasi identitas paket, manifest protokol 2, authority, dan tanda tangan kedelapan APK release di `lab/virtual-copies/build/hardening-apks/`.
- Masing-masing build lulus 15 tes. Tes mencakup migrasi protokol 1, pemulihan create dengan ID yang sama, slot tanpa jurnal, percobaan reset terlambat, penggantian runner, broadcast restore, pembatalan, serta runner B yang macet tanpa menahan A dan C. Lint companion dan runner A mencatat 0 error serta 3 peringatan per build. Suite aplikasi utama lulus 36 tes.
- Uji Settings Clear storage dan pengiriman broadcast sebenarnya, pemasangan langsung, persistensi, dan regresi lintas proses di API 36 masih tertunda. SDK melaporkan hypervisor tidak tersedia. Boot software dengan mode TCG membuat perangkat tetap `offline` di ADB. Status penerimaan tahap 5 tetap menunggu hasil uji perangkat. [Mode akselerasi emulator](https://developer.android.com/studio/run/emulator-commandline)
