# Build plan Virtual Copies dengan emulator lokal

Tujuan tahap ini adalah membuktikan tiga salinan dari satu APK utuh pada AVD lokal. APK asli tetap terpasang dan setiap sesi mempunyai nilai sendiri. Ini menerapkan [desain Virtual Copies](virtual-copies-design.md) dengan emulator sebagai gerbang pertama. Validasi native ARM64 dan firmware POCO berada di tahap perangkat fisik yang terpisah.

## Baseline yang sudah dijalankan

| Pemeriksaan | Hasil |
| --- | --- |
| Toolchain | Android CLI, ADB, JDK 21, dan Gradle wrapper proyek berjalan. |
| AVD lokal | `Medium_Phone_API_37.0` boot sebagai `emulator-5554`. API 37, build `user`, x86_64, page size 4096 byte, dan native bridge `libndk_translation.so`. |
| Build dan tes Doppelganger | `:app:assembleDebug` sukses. `:app:testDebugUnitTest` dijalankan ulang dan menghasilkan 36 lulus, 0 gagal, 0 skipped. |
| Smoke test | APK debug v2.0.1 dengan `targetSdk 36` terpasang di emulator. `MainActivity` aktif, dan Android CLI membaca **Work Sandbox Active** serta daftar aplikasi. Pengujian ini mencakup instalasi dan buka UI. |
| AVD Android 16 | Image `system-images/android-36/google_apis/x86_64` terpasang dan AVD `Doppelganger_Lab_API_36` berhasil boot. |
| Virtual Copies | Fixture yang disetujui, companion lab v1.2, dan tiga runner terpasang di AVD API 36. |
| AVD kompatibilitas | `Doppelganger_App_API_36` memakai image API 36 yang sama dengan data emulator terpisah. AVD ini dipakai khusus untuk OpenCalc. |

Pakai AVD API 37 untuk regresi tambahan. Gunakan AVD lab API 36 untuk menilai kompatibilitas dengan versi OS target. Utamakan runtime yang menyediakan build x86_64. Jika kandidat menyediakan ARM64 saja, periksa dukungan pada native bridge sebelum menjadikannya kandidat emulator. Hasil melalui translasi mencatat jalurnya secara eksplisit dan belum mewakili ARM64 native. Build companion tetap menggunakan `targetSdk 36` pada kedua AVD.

Untuk mengulang baseline Doppelganger, cocokkan serial dan nama AVD sebelum instalasi. Serial bisa dipakai ulang ketika AVD lain dijalankan.

~~~powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
adb -s emulator-5554 emu avd name
android install --device=emulator-5554 app\build\outputs\apk\debug\app-debug.apk
adb -s emulator-5554 shell am start -W --user 0 -n com.doppelganger.clone/.MainActivity
android layout --device=emulator-5554 --flat
~~~

## Build tahap 1

Proyek lab mempunyai [settings Gradle sendiri](../lab/virtual-copies/settings.gradle.kts). Kedua APK memakai compile dan target API 36. Fixture memakai satu Activity untuk menyimpan dan membaca dua marker secara independen. Companion tahap ini memiliki Activity status. APK lab memakai kunci debug lokal.

Jalankan dari root repositori. Jika SDK belum ditemukan oleh Gradle, isi `sdk.dir` di `lab/virtual-copies/local.properties` sesuai SDK lokal.

~~~powershell
.\gradlew.bat -p lab\virtual-copies :fixture:assembleDebug :companion:assembleDebug :fixture:lintDebug :companion:lintDebug --console=plain
~~~

| APK yang diuji | SHA-256 |
| --- | --- |
| `lab/virtual-copies/fixture/build/outputs/apk/debug/fixture-debug.apk` | `46cfb366bccfb3d937631dd03b7545abe6d58570482342060845ebb6afc4b77c` |
| `lab/virtual-copies/companion/build/outputs/apk/debug/companion-debug.apk` | `53ae23c9b972a2cdaeb2eda77a0029e7573538cc9a21a161d16eb557b0df5841` |

`apksigner verify` mengonfirmasi tanda tangan v2 untuk kedua APK dengan SHA-256 sertifikat debug `1ed9d9478eadc48cfaed53a73248306e140cc20c90c00c85b956dd87190b8c42`. Hash APK yang terpasang di AVD cocok dengan hash build lokal. Lint selesai dengan 0 error dan 3 warning per APK terkait target SDK, konfigurasi backup Android 12+, dan ikon launcher.

**Tahap 1 lulus di AVD.** AVD lab menjalankan API 36, build `userdebug`, x86_64 dengan native bridge `libndk_translation.so`, dan page size 4096 byte. Uji UI dimulai dengan kedua marker kosong. Setelah menulis `stage1-pref-36`, force-stop dan PID baru mengonfirmasi SharedPreferences masih menyimpan marker sementara SQLite tetap kosong. Setelah penulisan SQLite, UI membaca `stage1-pref-36` dan `stage1-sql-36` setelah Back dan buka ulang, lalu kembali membaca keduanya setelah reboot yang diverifikasi dengan perubahan boot ID. Companion berhasil dibuka dan menampilkan **Runtime not configured**.

## Build tahap 2

Kandidat yang diuji adalah loader lab berbasis SDK publik Android, dengan satu Activity fixture dan satu proses guest. VirtualApp Business belum tersedia sebagai artefak evaluasi lokal. Companion membuka pemilih file Android, menyalin APK ke penyimpanan privat sebagai file read-only, lalu memeriksa digest APK, sertifikat signer, package name, dan Activity. Hanya fixture yang dipatok saat build yang diterima. [Verifikasi fixture](../lab/virtual-copies/runtime/src/main/kotlin/com/doppelganger/virtualcopies/runtime/FixtureArtifact.kt) · [Aturan Android untuk dynamic code loading](https://developer.android.com/about/versions/14/behavior-changes-14#safer-dynamic-code-loading)

Sistem Android membuka entry Activity internal milik companion. Factory memuat kelas `FixtureActivity` dari DEX APK fixture dan meneruskan instansinya ke Android. Resource layout dan string juga dibaca dari APK yang sama. AVD menampilkan UI fixture yang asli sementara sistem mencatat entry sebagai `FixtureHostActivity` di companion. [Implementasi loader](../lab/virtual-copies/runtime/src/main/kotlin/com/doppelganger/virtualcopies/runtime/FixtureRuntime.kt) · [AppComponentFactory](https://developer.android.com/reference/android/app/AppComponentFactory) · [ResourcesProvider](https://developer.android.com/reference/android/content/res/loader/ResourcesProvider)

~~~powershell
.\gradlew.bat -p lab\virtual-copies :companion:assembleRelease :companion:lintRelease --console=plain
adb -s emulator-5554 emu avd name
android install --device=emulator-5554 lab\virtual-copies\companion\build\outputs\apk\release\companion-release.apk
~~~

APK release lab v1.1 menggunakan kunci debug lokal untuk memperbarui companion tahap 1. APK ini non-debuggable, menargetkan API 36, dan tidak meminta permission tambahan. SHA-256 historis build v1.1 yang terpasang adalah `812037a1a31250a1544aff293adbbfd7d3a5e12f47c1c1d52f2eb288cfb1681a`. Lokasi output release sekarang berisi v1.2. Build dan lint release tahap 2 lulus dengan 0 error dan 3 warning yang sama seperti tahap 1. Jika fixture uji dibangun ulang dengan digest atau sertifikat berbeda, patokan untuk build lab dapat diberikan melalui `-PfixtureApkSha256` dan `-PfixtureSignerSha256` setelah artefak uji baru diverifikasi.

| Pengujian di AVD API 36 | Hasil |
| --- | --- |
| Impor file dengan digest berbeda | Companion menolak file dan mencatat kegagalan SHA-256 sebelum memuat DEX. |
| Jalankan APK fixture tahap 1 | APK asli dengan SHA-256 tahap 1 berhasil diimpor. UI menampilkan `Fixture build 1.0 (1)` serta dua marker kosong. Log mencatat kelas fixture dimuat dari APK terverifikasi. |
| Tulis data, kembali, lalu buka ulang | SharedPreferences dan SQLite pada guest menyimpan `stage2-guest-36`. Keduanya terbaca kembali setelah Back, buka ulang, lalu force-stop dan restart companion. |
| Bandingkan dengan instalasi asli | Instalasi asli tetap menyimpan `stage1-pref-36` dan `stage1-sql-36`. Package Manager tetap menampilkan satu paket fixture dan proses guest berada di UID companion. |
| Reboot dan buka ulang | Boot ID berubah dan Android selesai boot. Companion bisa membuka guest lagi tanpa impor ulang. Kedua marker guest dan kedua marker instalasi asli tetap bernilai sama seperti sebelum reboot. |

**Tahap 2 lulus untuk fixture pada AVD API 36.** Build ini membuktikan eksekusi satu Activity fixture dan pemisahan datanya dari instalasi asli. Proses guest berbagi UID dengan companion. Banyak salinan, pemisahan data antarsalinan, dan APK pihak ketiga masih membutuhkan desain dan pengujian lanjutan. ADB dipakai untuk instalasi dan pengujian UI tanpa grant permission.

## Build tahap 3

Companion v1.2 mengelola tiga runner lab yang terpasang sebagai paket Android berbeda. Masing-masing menerima salinan persis dari APK fixture yang diverifikasi dan menjalankan Activity asli dengan penyimpanan privat milik UID runner. Paket fixture asli tetap terpasang. Jalur **Open Stage 2 session** tetap tersedia di lab untuk data sesi lama. Ketiga runner harus terpasang di AVD agar tiga slot tersedia.

Companion memeriksa paket, kelas provider, dan sertifikat sebelum membuka IPC. Runner juga memeriksa permission signature, paket, dan UID controller pada setiap panggilan. Jurnal atomik menyimpan UUID salinan, slot, dan ID operasi sebelum mengirim create atau delete. Saat dibuka kembali, companion memeriksa jurnal terhadap status runner. Untuk delete, runner meminta Android menghapus data paket runner tersebut. Slot baru tersedia setelah status kosong dikonfirmasi. [Jurnal companion](../lab/virtual-copies/companion/src/main/kotlin/com/doppelganger/virtualcopies/companion/CopyController.kt) · [Kontrol runner](../lab/virtual-copies/runner/src/main/kotlin/com/doppelganger/virtualcopies/runner/RunnerControlProvider.kt) · [API penghapusan data Android](https://developer.android.com/reference/android/app/ActivityManager#clearApplicationUserData())

~~~powershell
.\gradlew.bat -p lab\virtual-copies :companion:assembleRelease :runner:assembleRelease :companion:lintRelease :runner:lintSlotARelease --console=plain
~~~

APK companion berada di `lab/virtual-copies/companion/build/outputs/apk/release/`. Tiga APK runner berada di `lab/virtual-copies/runner/build/outputs/apk/slotA/release/`, `slotB/release/`, dan `slotC/release/`. Instal companion sebelum ketiga runner agar permission signature sudah terdaftar. Untuk tes interupsi, `:companion:assembleDebug -PvirtualCopiesRecoveryTest=true` memberi jeda konfirmasi enam detik. Interval release tetap 900 ms.

| Uji AVD API 36 | Bukti |
| --- | --- |
| Identitas dan izin | Package Manager melaporkan UID 10216 untuk fixture asli dan UID 10219, 10220, serta 10221 untuk runner A, B, dan C. Uji panggilan provider dari shell ditolak oleh permission signature. AVD tetap menggunakan user 0. |
| Create C terputus | Runner menerima operasi. Setelah force-stop, jurnal masih mencatat `CREATING`. Proses companion baru mengonfirmasi UUID dan ID operasi yang sama satu kali. |
| Rename A | Nama berubah menjadi **Alpha**. UUID, ID operasi, dan kedua nilai lama tetap sama. |
| Persistensi setelah reboot | Boot ID berubah. Alpha, B, dan C masing-masing membuka Activity asli dengan dua nilai `stage3-a`, `stage3-b`, dan `stage3-c`. Instalasi asli tetap membaca `stage1-pref-36` dan `stage1-sql-36`. |
| Delete B terputus dan Open saat menunggu | Open B tidak membuka guest selama `DELETING`. Jurnal tetap mencatat penghapusan setelah force-stop. Proses companion baru mengonfirmasi `DELETED` satu kali dan menghilangkan tombol Open untuk B lama. |
| Penggunaan ulang slot B | B baru mendapat UUID berbeda dan membuka SharedPreferences serta SQLite yang kosong. Alpha, C, dan instalasi asli tetap menyimpan nilai masing-masing setelah penghapusan. |
| Build release | Companion non-debuggable membuka Alpha, B baru, C, dan sesi tahap 2 dengan nilai yang diharapkan. File tidak disetujui ditolak. Impor ulang fixture yang benar mempertahankan ketiga salinan. |

**Tahap 3 lulus untuk fixture pada AVD API 36.** Keempat APK release lulus verifikasi tanda tangan, dan byte APK yang terpasang cocok dengan output build. Lint release companion dan runner A selesai dengan 0 error dan masing-masing 3 warning. AVD ditinggalkan dengan companion release v1.2 dan salinan Alpha, B baru, serta C. Hasil ini berlaku untuk fixture yang disetujui dan tiga runner tetap di emulator. APK aplikasi pihak ketiga memerlukan validasi tersendiri.

## Build tahap 4

Aplikasi representatif yang dipilih adalah **OpenCalc 3.2.1**, sebuah kalkulator open-source dengan riwayat lokal. APK rilis upstream berukuran 2.298.891 byte, menargetkan API 35, dan dipasang langsung sebagai pembanding. SHA-256 `43b6befd1fecc686ba1611bbda18896cc26d966047e788be995def569a4510f3` cocok dengan metadata rilis. Sertifikat APK yang diverifikasi dengan `apksigner` memiliki SHA-256 `21050fd6d36798d9758b6ca5202aeb50a5bbbdc756141d94e36f6c8c168c0959`. Skenario memakai kalkulator dan riwayat lokal sehingga login tidak berlaku. [Rilis resmi OpenCalc](https://github.com/clementwzk/OpenCalc/releases/tag/v3.2.1)

Build kompatibilitas mematok APK, signer, package, dan kelas **MainActivity** OpenCalc. Loader memasang tema dari metadata APK sebelum Activity dibuat dan menyediakan class loader untuk komponen AppCompat dari APK yang sama. Output build masuk `lab/virtual-copies/build/compatibility/`, sehingga output tahap 3 tetap tersimpan. [Loader lab](../lab/virtual-copies/runtime/src/main/kotlin/com/doppelganger/virtualcopies/runtime/FixtureRuntime.kt) · [AppComponentFactory](https://developer.android.com/reference/android/app/AppComponentFactory#instantiateClassLoader(java.lang.ClassLoader,android.content.pm.ApplicationInfo))

~~~powershell
.\gradlew.bat -p lab\virtual-copies :companion:assembleRelease :runner:assembleRelease `
  :companion:lintRelease :runner:lintSlotARelease `
  '-PlabCompatibility=true' `
  '-PfixturePackageName=com.darkempire78.opencalculator' `
  '-PfixtureActivityClass=com.darkempire78.opencalculator.activities.MainActivity' `
  '-PfixtureApkSha256=43b6befd1fecc686ba1611bbda18896cc26d966047e788be995def569a4510f3' `
  '-PfixtureSignerSha256=21050fd6d36798d9758b6ca5202aeb50a5bbbdc756141d94e36f6c8c168c0959'
~~~

Instal companion dan tiga runner dari direktori kompatibilitas di AVD `Doppelganger_App_API_36`. Pola path APK sama dengan tahap 3 di dalam direktori output setiap modul. Impor APK upstream yang dipasang sebagai pembanding. Periksa riwayat kosong sebelum membuat kalkulasi berbeda di tiap salinan.

| Sesi di AVD API 36 | UID | Satu-satunya entri riwayat sebelum dan sesudah reboot |
| --- | --- | --- |
| Instalasi asli OpenCalc | 10216 | `13+1=14` |
| Calc-A | 10219 | `12+1=13` |
| Calc-B | 10220 | `31+1=32` |
| Calc-C | 10221 | `41+1=42` |

**Tahap 4 lulus untuk kalkulasi dan riwayat OpenCalc 3.2.1.** Semua salinan mulai dengan riwayat kosong. Setelah reboot yang dikonfirmasi dari perubahan boot ID, masing-masing runner kembali membuka `MainActivity` dari APK terverifikasi. Setiap riwayat tetap berisi tepat satu entri miliknya. Companion dan runner menggunakan user 0 dan tidak memerlukan grant ADB. Panggilan shell ke provider kontrol ditolak oleh permission signature.

APK upstream dan keempat APK lab yang terpasang cocok dengan hash file lokal. Lint release companion dan runner A lulus dengan 0 error dan 3 warning masing-masing. Source runtime juga berhasil dikompilasi dengan konfigurasi fixture tahap 3. AVD tahap 3 tetap memakai APK companion sebelumnya dan menampilkan **Alpha**, **B**, dan **C** siap dibuka.

Kompatibilitas ini mencakup Activity utama OpenCalc pada AVD x86_64. Package Manager tidak menemukan `SettingsActivity` OpenCalc pada runner. Loader belum menjalankan inisialisasi Application OpenCalc, Activity lain, atau layanan Quick Settings. Hasil tidak mencakup APK split dan aplikasi lain.

## Urutan build

| Tahap | Yang dibangun atau disiapkan | Syarat lulus |
| --- | --- | --- |
| **1. Fixture dan AVD** | Buat build Gradle mandiri untuk APK fixture dan companion eksperimen. Mulai dengan satu APK fixture universal milik sendiri, satu Activity sederhana, dan kontrol untuk membaca serta menulis nilai di SharedPreferences dan SQLite. Tampilkan ID build fixture di layarnya. Catat SHA-256 dan sertifikatnya. Pasang fixture sebagai aplikasi asli di AVD. | Activity asli terlihat dan nilai uji tetap tersimpan setelah tutup, buka, dan reboot. AVD API 36 tersedia saat mulai menilai kompatibilitas Android 16. |
| **2. Pilih runtime dan buktikan satu launch** | Catat versi, sumber, izin penggunaan, ABI, target SDK host, dan dependensi kandidat. Sambungkan satu kandidat ke companion dengan fungsi impor APK dan buka satu instance. Validasi signer dan hash fixture. Uji build non-debuggable yang ditandatangani kunci lab dengan `targetSdk 36`. | Ketukan **Buka** dari companion menampilkan Activity fixture dengan perilaku aslinya. Bisa memasukkan nilai, kembali, lalu buka ulang. Instalasi asli tetap punya nilai sendiri. Jika artefak yang sesuai belum tersedia, tahap ini tercatat terblokir. [Riset kandidat](virtual-copies-research.md#kandidat-runtime) |
| **3. Tiga salinan dan pemulihan** | Tambahkan UUID, instance ID stabil, penyimpanan instance, dan jurnal operasi create dan delete. Implementasikan ulang nama tanpa perubahan data, pemulihan setelah proses mati, dan penghapusan yang menunggu konfirmasi engine. | Seluruh skenario inti pada matriks di bawah lulus menggunakan runtime sebenarnya. |
| **4. Satu aplikasi representatif** | Uji APK asli aplikasi yang diizinkan untuk pengujian, beserta split yang diperlukan jika ada. Pakai akun uji bila alur memakai login. Uji pemisahan akses guest dan companion pada batas eksekusi kandidat. | Tiga salinan bisa dibuka, dipakai, dan dibuka lagi dengan data tersendiri. Ketidakcocokan dicatat per versi aplikasi, runtime, dan image AVD. Dengan UID bersama, pemisahan folder hanya memenuhi pengujian fixture internal. |
| **5. Integrasi setelah bukti lokal** | Tambah tab Virtual Copies dan IPC Personal bertipe yang menghubungkan Doppelganger dengan companion. Verifikasi pairing, versi protokol, serta launch foreground. Jalankan regresi Work Profile pada AVD uji. | Alur lengkap dari UI lulus. Pengamanan Work Profile, AIDL, dan `ApkProvider` mengikuti [AGENTS.md](../AGENTS.md). |

Proyek lab memiliki Gradle settings sendiri. Gradle root Doppelganger tetap menggunakan `:app` tunggal. Fixture dan pekerjaan persiapan AVD dapat diselesaikan saat artefak kandidat belum tersedia. Mesin uji atau stub boleh dipakai untuk menguji jurnal operasi, sementara kelulusan tahap 2–4 membutuhkan runtime yang benar-benar menjalankan guest.

Jika ada kegagalan yang mengarah ke permission, catat operasi yang gagal dan izin yang didokumentasikan untuk operasi itu. Bandingkan skenario yang sama sebelum dan sesudah grant pada companion lab. Buka kembali dari launcher setelah reboot tanpa mengulang grant atau menjalankan shell service. Perintah ADB lain dipakai untuk persiapan atau observasi tes.

## Matriks uji emulator

| Kasus | Langkah | Hasil yang diharapkan |
| --- | --- | --- |
| Activity guest asli | Dari companion, impor APK yang sama dengan instalasi asli dan jalankan satu instance. Masukkan nilai berbeda di instalasi asli dan guest. | ID build fixture sama. Nilai tiap sesi berbeda dan hanya instalasi asli terlihat sebagai paket fixture di Package Manager Android. |
| Empat sesi persisten | Simpan `original`, `A`, `B`, dan `C` di SharedPreferences dan SQLite masing-masing. Buka bergantian, hentikan proses companion, lalu reboot AVD. | Semua nilai tetap terpisah setelah setiap putaran. |
| Hapus dan buat ulang | Hapus B, coba buka UUID B lama, lalu buat salinan dengan nama B lagi. | UUID lama tidak dapat dibuka. UUID baru mempunyai data kosong. A, C, dan asli tetap mempertahankan nilainya. |
| Create terputus | Hentikan companion setelah runtime membuat instance dan sebelum jurnal mengonfirmasi hasil. Ulangi ID permintaan yang sama. | Hanya satu instance terkait UUID tersebut. Status menjadi **Siap** setelah instance ditemukan kembali. |
| Delete terputus dan Open bersamaan | Buat B sedang menghapus, coba buka B, lalu hentikan companion di tengah proses. | Open B ditolak selama delete. Reconnect memulihkan status dari runtime. Data A dan C beserta APK bersama tetap tersedia. |
| Impor dan setup ditolak | Coba APK yang tidak cocok dengan hash atau signer fixture. Bila ada grant, uji kondisi izin dicabut dan coba buka. | APK ditolak sebelum dimuat. Operasi yang memerlukan izin menampilkan penyebab dan data salinan tetap utuh. |
| Koneksi dan regresi | Putuskan lalu sambung kembali companion. Jalankan UI Work Profile pada AVD uji sesuai checklist. | Daftar kembali ke status yang dikonfirmasi companion. Alur Work Profile lulus dengan fixture. [Checklist regresi](testing.md#os-level-regression-checklist) |

Catat nama AVD, API, ABI, native bridge, versi dan hash APK, izin yang dipakai, serta hasil setiap kasus. Simpan bukti dari UI fixture dan log yang relevan. Untuk kasus reboot, catat apakah launch berjalan tanpa pengulangan setup. Hasil emulator membuktikan kombinasi build dan image yang diuji.

**Baseline kompatibilitas tahap 4** adalah kalkulasi dan riwayat OpenCalc 3.2.1 di tiga runner pada AVD API 36. Integrasi aplikasi utama menjadi tahap terpisah.
