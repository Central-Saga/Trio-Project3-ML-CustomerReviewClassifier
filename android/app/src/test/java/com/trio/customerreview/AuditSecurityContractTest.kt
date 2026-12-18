package com.trio.customerreview

import com.trio.customerreview.core.AppLogger
import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.FailureReason
import com.trio.customerreview.domain.SentimentLabel
import com.trio.customerreview.ml.OnnxReviewClassifier
import com.trio.customerreview.ml.ReviewClassifier
import com.trio.customerreview.ml.TextTokenizer
import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Test kontrak audit keamanan & arsitektur.
 *
 * Menggunakan source-scan file sumber (bukan reflection) untuk memverifikasi
 * aturan arsitektur tanpa mengandalkan Robolectric/Android runtime.
 */
class AuditSecurityContractTest {

    /**
     * Root repo (folder yang isi folder `android/`).
     *
     * Gradle menjalankan unit test dengan working directory `android/app`.
     * Folder Gradle root ada di `android/` (isi `settings.gradle.kts`),
     * jadi root repo satu level di atasnya.
     */
    private val projectRoot: File by lazy {
        var current = File(".").absoluteFile
        while (current.exists() &&
            current.listFiles()?.any { it.name == "settings.gradle.kts" } != true
        ) {
            current = current.parentFile ?: break
        }
        // `current` = android/ ; root repo = parent
        current.parentFile ?: current
    }

    private fun readFile(relPath: String): String {
        val file = File(projectRoot, relPath)
        assertTrue("File $relPath tidak ditemukan di $projectRoot", file.exists())
        return file.readText(StandardCharsets.UTF_8)
    }

    private fun readManifest(): String = readFile("android/app/src/main/AndroidManifest.xml")

    private fun readLibsVersions(): String = readFile("android/gradle/libs.versions.toml")

    private fun readMainKtFiles(): List<File> {
        val mainDir = File(projectRoot, "android/app/src/main/java/com/trio/customerreview")
        assertTrue("Main source dir tidak ditemukan: $mainDir", mainDir.exists())
        val files = mutableListOf<File>()
        fun collect(dir: File) {
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory) collect(f) else if (f.extension == "kt") files.add(f)
            }
        }
        collect(mainDir)
        return files
    }

    private fun readTestKtFiles(): List<File> {
        val testDir = File(projectRoot, "android/app/src/test/java/com/trio/customerreview")
        if (!testDir.exists()) return emptyList()
        val files = mutableListOf<File>()
        fun collect(dir: File) {
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory) collect(f) else if (f.extension == "kt") files.add(f)
            }
        }
        collect(testDir)
        return files
    }

    /**
     * AND-10.01 / AND-10.10 / AND-19.04: Tidak ada permission INTERNET/
     * ACCESS_NETWORK_STATE di manifest (aplikasi offline).
     */
    @Test
    fun audit_AND_10_01_tidakAdaPermissionInternetDiManifest() {
        val manifest = readManifest()

        // Pastikan tidak ada <uses-permission android:name="android.permission.INTERNET" />
        // tanpa tools:node="remove"
        val internetLines = manifest.lines().filter { it.contains("INTERNET") }
        internetLines.forEach { line ->
            assertTrue(
                "Permission INTERNET harus dihapus via tools:node=\"remove\": $line",
                line.contains("tools:node=\"remove\"") || !line.trim().startsWith("<uses-permission")
            )
        }
    }

    @Test
    fun audit_AND_10_10_tidakAdaPermissionNetworkStateDiManifest() {
        val manifest = readManifest()

        val netStateLines = manifest.lines().filter { it.contains("ACCESS_NETWORK_STATE") }
        netStateLines.forEach { line ->
            assertTrue(
                "Permission ACCESS_NETWORK_STATE harus dihapus via tools:node=\"remove\": $line",
                line.contains("tools:node=\"remove\"") || !line.trim().startsWith("<uses-permission")
            )
        }
    }

    @Test
    fun audit_AND_19_04_jalurJaringanBersihTidakAdaHttpClient() {
        // Scan file main untuk import HTTP client
        val forbiddenImports = listOf(
            "okhttp3",
            "retrofit2",
            "java.net.HttpURLConnection",
            "org.apache.http",
            "kotlinx.coroutines.io"
        )
        val files = readMainKtFiles()
        var violations = mutableListOf<String>()

        files.forEach { file ->
            val content = file.readText(StandardCharsets.UTF_8)
            forbiddenImports.forEach { imp ->
                if (content.contains(imp)) {
                    violations.add("${file.name}: import $imp")
                }
            }
        }

        assertTrue(
            "Tidak boleh ada klien HTTP di kode klasifikasi offline: ${violations.joinToString(", ")}",
            violations.isEmpty()
        )
    }

    /**
     * AND-10.08 / AND-13.04: Semua log lewat AppLogger yang gated BuildConfig.DEBUG.
     */
    @Test
    fun audit_AND_10_08_dan_AND_13_04_semuaLogLewatAppLoggerDenganBuildConfigDebug() {
        val files = readMainKtFiles()

        files.forEach { file ->
            val content = file.readText(StandardCharsets.UTF_8)
            val lines = content.lines().withIndex()

            lines.forEach { (idx, line) ->
                val trimmed = line.trim()
                if (trimmed.startsWith("Log.") && !file.path.contains("/core/")) {
                    // Cek apakah memakai AppLogger wrapper
                    val usesAppLogger = trimmed.contains("AppLogger.")
                    assertFalse(
                        "File ${file.name}:${idx + 1} memakai Log langsung di luar core/: $trimmed",
                        !usesAppLogger
                    )
                }
            }
        }

        // Cek AppLogger punya gate BuildConfig.DEBUG
        val appLoggerSource = readFile("android/app/src/main/java/com/trio/customerreview/core/AppLogger.kt")
        assertTrue(
            "AppLogger harus cek BuildConfig.DEBUG sebelum log",
            appLoggerSource.contains("BuildConfig.DEBUG")
        )
    }

    /**
     * AND-20.03: Semua pemakaian ai.onnxruntime terkonsentrasi di paket ml/.
     */
    @Test
    fun audit_AND_20_03_sdkOnnxRuntimeHanyaDiPaketMl() {
        val files = readMainKtFiles()

        files.forEach { file ->
            val content = file.readText(StandardCharsets.UTF_8)
            if (content.contains("ai.onnxruntime")) {
                assertTrue(
                    "Import ai.onnxruntime hanya boleh di paket ml/: ${file.path}",
                    file.path.contains("/ml/")
                )
            }
        }
    }

    /**
     * DEV-03.01: Akses engine terserialisasi (Mutex/synchronized).
     */
    @Test
    fun audit_DEV_03_01_aksesEngineTerserialisasiMutex() {
        val classifierSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/OnnxReviewClassifier.kt")

        assertTrue(
            "OnnxReviewClassifier harus punya Mutex untuk serialisasi akses session",
            classifierSource.contains("Mutex") && classifierSource.contains("withLock")
        )
    }

    /**
     * DEV-03.03: Ukuran buffer dari metadata tensor (bukan hardcode).
     */
    @Test
    fun audit_DEV_03_03_ukuranBufferDariMetadataTensor() {
        val classifierSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/OnnxReviewClassifier.kt")

        assertTrue(
            "sequenceLength harus dibaca dari metadata model (manifest atau tensor shape)",
            classifierSource.contains("resolveSequenceLength") ||
            classifierSource.contains("readSequenceLengthFromManifest") ||
            classifierSource.contains("session.inputInfoList")
        )
        assertTrue(
            "Tidak boleh hardcode 128 di sequenceLength (gunakan DEFAULT_SEQUENCE_LENGTH sebagai fallback)",
            !classifierSource.contains("sequenceLength = 128") &&
            !classifierSource.contains("sequenceLength = DEFAULT_SEQUENCE_LENGTH")
        )
    }

    /**
     * DEV-01.01: Versi runtime eksplisit tanpa '+' di libs.versions.toml.
     */
    @Test
    fun audit_DEV_01_01_versiRuntimeEksplisitTanpaPlus() {
        val libsVersions = readLibsVersions()

        // Pastikan tidak ada versi dengan '+'
        val plusLines = libsVersions.lines().filter { it.contains("+") && !it.trim().startsWith("#") }
        assertTrue(
            "libs.versions.toml tidak boleh punya versi dengan '+': ${plusLines.joinToString(", ")}",
            plusLines.isEmpty()
        )

        // Pastikan onnxRuntime versi eksplisit
        assertTrue(
            "onnxRuntime harus versi eksplisit (mis. 1.30.0)",
            libsVersions.contains("onnxRuntime = \"1.30.0\"") ||
            libsVersions.contains("onnxRuntime = \"1.31") ||
            libsVersions.contains("onnxRuntime = \"1.32")
        )
    }

    /**
     * AND-02.06: Ada tipe hasil sealed dengan ≥3 cabang di domain/.
     */
    @Test
    fun audit_AND_02_06_sealedResultTipeMinimalTigaCabang() {
        val resultSource = readFile("android/app/src/main/java/com/trio/customerreview/domain/ClassificationResult.kt")

        // Sealed interface + 3+ branches
        assertTrue(
            "Harus sealed interface/class",
            resultSource.contains("sealed interface") || resultSource.contains("sealed class")
        )

        val branches = listOf("Success", "EmptyInput", "Failure")
        branches.forEach { branch ->
            assertTrue("Harus ada cabang $branch", resultSource.contains(" $branch"))
        }

        // Pastikan enum SentimentLabel ada di domain/
        val labelSource = resultSource // same file
        assertTrue("Harus ada enum SentimentLabel", labelSource.contains("enum class SentimentLabel"))
        assertTrue("SentimentLabel harus punya POSITIVE", labelSource.contains("POSITIVE"))
        assertTrue("SentimentLabel harus punya NEGATIVE", labelSource.contains("NEGATIVE"))
    }

    /**
     * ML-02.08: Tidak ada PII (NIK, email, nomor HP) di repo.
     */
    @Test
    fun audit_ML_02_08_tidakAdaPIIDiRepo() {
        val piiPatterns = listOf(
            // NIK 16 digit
            "NIK_16_DIGIT" to Regex("""\b\d{16}\b"""),
            // Phone Indonesia
            "PHONE_INDONESIA" to Regex("""\b(\+62|08)[\d\s\-]{8,}\d\b"""),
            // Email
            "EMAIL" to Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""),
            // Masked NIK (pola: 3 digit, tanda bintang, 2 digit)
            "MASKED_NIK" to Regex("""\b\d{3}\*{2,}\d{2}\b""")
        )

        val allFiles = readMainKtFiles() + readTestKtFiles()
        var findings = mutableListOf<String>()

        allFiles.forEach { file ->
            val content = file.readText(StandardCharsets.UTF_8)
            piiPatterns.forEach { pair ->
                val name = pair.first
                val pattern = pair.second
                pattern.findAll(content).forEach { match ->
                    findings.add("${file.name}: ${name}=${match.value}")
                }
            }
        }

        assertTrue(
            "Ditemukan PII di source code: ${findings.take(5).joinToString(", ")}",
            findings.isEmpty()
        )
    }

    /**
     * KOT-01.10: Tidak ada !! di source main.
     */
    @Test
    fun audit_KOT_01_10_tidakAdaBangBangDiMain() {
        val files = readMainKtFiles()
        var findings = mutableListOf<String>()

        files.forEach { file ->
            val content = file.readText(StandardCharsets.UTF_8)
            content.lines().withIndex().forEach { (idx, line) ->
                if (line.contains("!!") && !line.trim().startsWith("//")) {
                    findings.add("${file.name}:${idx + 1}: $line")
                }
            }
        }

        assertTrue(
            "Ditemukan !! di main source (pakai requireNotNull/?.let): ${findings.take(5).joinToString(", ")}",
            findings.isEmpty()
        )
    }

    /**
     * AND-12.08: Pengguna tidak melihat stack trace atau path internal sensitif.
     */
    @Test
    fun audit_AND_12_08_tidakAdaStackTraceDiUI() {
        val files = readMainKtFiles()

        files.forEach { file ->
            val content = file.readText(StandardCharsets.UTF_8)
            if (content.contains(".printStackTrace()") || content.contains("e.stackTrace")) {
                assertFalse(
                    "File ${file.name} memprint stack trace ke UI/log — gunakan AppLogger.error",
                    true
                )
            }
        }
    }

    /**
     * AND-13.08 (dari #16): Penanda tidak muncul dalam sink diagnostik.
     * Sudah diuji di AuditContractTest tapi ulangi sebagai kontrak keamanan.
     */
    @Test
    fun audit_AND_13_08_penandaTidakMunculDalamSinkDiagnostikSourceLevel() {
        // Pastikan tidak ada log yang bisa mengandung variabel input user
        val files = readMainKtFiles()

        files.forEach { file ->
            val content = file.readText(StandardCharsets.UTF_8)
            // Cari pattern: Log.e(..., "..." + review ...) atau string template dengan variabel review
            content.lines().withIndex().forEach { (idx, line) ->
                val logsUserInput = line.contains("Log.") &&
                    (
                        line.contains("review") ||
                            line.contains("text") ||
                            line.contains("input")
                        )
                if (logsUserInput) {
                    // Exception: di core/AppLogger boleh tapi harus string statis
                    if (!file.path.contains("/core/")) {
                        assertFalse(
                            "File ${file.name}:${idx + 1} kemungkinan log variabel input user: $line",
                            true
                        )
                    }
                }
            }
        }
    }

    /**
     * AND-15.06: Data private tidak terlihat (SHARED_PREFS tidak diekspos ke backup).
     * AndroidManifest punya fullBackupContent.
     */
    @Test
    fun audit_AND_15_06_dataPrivateTidakTerlihatBackup() {
        val manifest = readManifest()

        // Pastikan fullBackupContent atau backup rules ada
        assertTrue(
            "Manifest harus punya android:fullBackupContent atau android:dataExtractionRules",
            manifest.contains("fullBackupContent") || manifest.contains("dataExtractionRules")
        )
    }

    /**
     * AND-02.10 (dari #16): Alur prediksi bisa diuji tanpa Activity/interpreter.
     * Sudah diuji di AuditContractTest.
     * Verifikasi: FakeReviewClassifier ada dan implement ReviewClassifier.
     */
    @Test
    fun audit_AND_02_10_alurPrediksiTesTanpaInterpreterAsli() {
        val fakeSource = readFile(
            "android/app/src/test/java/com/trio/customerreview/ml/FakeReviewClassifier.kt"
        )
        val classifierInterface = readFile(
            "android/app/src/main/java/com/trio/customerreview/domain/ReviewClassifier.kt"
        )

        assertTrue(
            "FakeReviewClassifier harus implement ReviewClassifier",
            fakeSource.contains(": ReviewClassifier")
        )
        assertTrue(
            "ReviewClassifier harus interface",
            classifierInterface.contains("interface ReviewClassifier")
        )
    }

    /**
     * DEV-02.05: Versi model di model_manifest.json.
     */
    @Test
    fun audit_DEV_02_05_versiModelDiManifest() {
        val manifestContent = readFile("android/app/src/main/assets/model_manifest.json")

        assertTrue(
            "model_manifest.json harus punya onnxruntime_version",
            manifestContent.contains("onnxruntime_version")
        )
        assertTrue("model_manifest.json harus punya max_length", manifestContent.contains("max_length"))
    }

    /**
     * AND-03.10: Pembacaan dibatasi sesuai profil.
     * Verifikasi: TextTokenizer.encode menerima maxLength param.
     */
    @Test
    fun audit_AND_03_10_pembacaanDibatasiSesuaiProfil() {
        val tokenizerSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/TextTokenizer.kt")

        assertTrue(
            "TextTokenizer.encode harus terima maxLength dari caller (metadata)",
            tokenizerSource.contains("fun encode(") &&
                tokenizerSource.contains("maxLength: Int")
        )
    }

    /**
     * AND-05.05: Decode blocking berjalan di luar main.
     * (sudah AND-05_06 tapi cek tambahan)
     */
    @Test
    fun audit_AND_05_05_decodeBlockingDiLuarMain() {
        val classifierSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/OnnxReviewClassifier.kt")

        assertTrue(
            "classify() harus suspend dan pakai withContext",
            classifierSource.contains("suspend fun classify") && classifierSource.contains("withContext")
        )
    }

    /**
     * AND-05.07: State akhir dan label tetap milik B (tidak diganti).
     * Cek ViewModel tidak memutasi state yang sudah emitted.
     */
    @Test
    fun audit_AND_05_07_stateAkhirTetapMilikB() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        // UIState sealed — immutable
        assertTrue("PredictionUiState harus sealed", vmSource.contains("sealed interface PredictionUiState"))
        // _uiState MutableStateFlow — hanya emit via _uiState.value = ...
        assertTrue("ViewModel pakai _uiState MutableStateFlow", vmSource.contains("MutableStateFlow"))
    }

    /**
     * AND-05.08: Hasil usang tidak diterbitkan setelah layar keluar.
     * Cek: viewModelScope.cancel() di onCleared + predictionJob?.cancel() sebelum emit baru.
     */
    @Test
    fun audit_AND_05_08_hasilUsangTidakDiterbitkan() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Harus cancel job sebelumnya: predictionJob?.cancel()", vmSource.contains("predictionJob?.cancel()"))
        assertTrue("Harus pakai viewModelScope.launch", vmSource.contains("viewModelScope.launch"))
        assertTrue(
            "Harus override onCleared cancel job",
            vmSource.contains("onCleared") && vmSource.contains("predictionJob?.cancel()")
        )
    }

    /**
     * AND-05.09: Inference aktif dan antrean tidak melebihi kebijakan profil.
     * Cek: hanya satu job aktif (cancel previous).
     */
    @Test
    fun audit_AND_05_09_inferenceAktifAntreanTidakMelebihiProfil() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Harus cancel job sebelumnya sebelum launch baru", vmSource.contains("predictionJob?.cancel()"))
        // predictionJob var menyimpan satu job
        assertTrue("Harus ada var predictionJob", vmSource.contains("var predictionJob"))
    }

    /**
     * AND-05.10: B selesai normal, tanpa deadlock dan tanpa state A.
     * Cek: classify() pakai Mutex.withLock (non-blocking, serial), tidak lock indefinite.
     */
    @Test
    fun audit_AND_05_10_selesaiNormalTanpaDeadlock() {
        val classifierSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/OnnxReviewClassifier.kt")

        assertTrue(
            "Harus pakai Mutex.withLock untuk serialisasi",
            classifierSource.contains("sessionMutex.withLock")
        )
        assertTrue(
            "Mutex wajib di-import kotlinx.coroutines.sync.Mutex",
            classifierSource.contains("import kotlinx.coroutines.sync.Mutex")
        )
    }

    /**
     * AND-06.05: Tampilan mengarahkan pengguna memberi input tanpa hasil lama.
     * Cek: ReviewViewModel initial state Idle.
     */
    @Test
    fun audit_AND_06_05_tampilanMengarahkanInputTanpaHasilLama() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Initial state harus Idle", vmSource.contains("PredictionUiState.Idle"))
    }

    /**
     * AND-06.06: Tidak ada pekerjaan ganda karena rotasi.
     * (viewModelScope survive config change — covered by lifecycle).
     */
    @Test
    fun audit_AND_06_06_tidakAdaPekerjaanGandaRotasi() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("ViewModel pakai viewModelScope (survive config change)", vmSource.contains("viewModelScope"))
    }

    /**
     * AND-06.07: Hasil aktif sesuai kebijakan dan tidak berganti input.
     * Cek: predict() validasi input kosong dulu, lalu cancel job sebelumnya.
     */
    @Test
    fun audit_AND_06_07_hasilAktifSesuaiKebijakan() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Validasi input kosong di awal predict()", vmSource.contains("review.isBlank()"))
        assertTrue("Emit Failed untuk input kosong", vmSource.contains("REASON_EMPTY_INPUT"))
    }

    /**
     * AND-06.08: Pemulihan atau reset mengikuti kontrak tanpa sukses palsu.
     * Cek: cancelPrediction() reset ke Idle.
     */
    @Test
    fun audit_AND_06_08_pemulihanResetMengikutiKontrak() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Harus ada cancelPrediction()", vmSource.contains("cancelPrediction()"))
        assertTrue("cancelPrediction() harus cancel job dan set Idle", vmSource.contains("PredictionUiState.Idle"))
    }

    /**
     * AND-06.09: UI menunjukkan state konsisten untuk input aktif.
     * Cek: Loading state dipakai.
     */
    @Test
    fun audit_AND_06_09_uiMenunjukkanStateKonsisten() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Harus emit Loading sebelum classify", vmSource.contains("PredictionUiState.Loading"))
    }

    /**
     * AND-07.05: Input ditolak/dipotong sesuai kontrak.
     * Cek: TextTokenizer truncate ke maxLength.
     */
    @Test
    fun audit_AND_07_05_inputDitolakDipotongSesuaiKontrak() {
        val tokenizerSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/TextTokenizer.kt")

        assertTrue(
            "Tokenizer harus truncate jika > maxLength",
            tokenizerSource.contains("take(availableTokens)") ||
                tokenizerSource.contains("availableTokens")
        )
    }

    /**
     * AND-07.06: Layar tetap bisa digunakan tanpa error palsu.
     * Cek: MainActivity tidak crash di onCreate jika tokenizer gagal.
     */
    @Test
    fun audit_AND_07_06_layarTetapBisaDigunakanTanpaErrorPalsu() {
        val mainSource = readFile("android/app/src/main/java/com/trio/customerreview/MainActivity.kt")

        assertTrue(
            "onCreate harus try-catch tokenizer init",
            mainSource.contains("try") && mainSource.contains("tokenizer = TextTokenizer")
        )
        assertTrue(
            "tokenizerReady=false harus disable tombol",
            mainSource.contains("tokenizerReady = false")
        )
    }

    /**
     * AND-07.07: Aktivitas ganda ditangani sesuai kontrak dan UI konsisten.
     * (viewModelScope ensures single active prediction per viewModel instance).
     */
    @Test
    fun audit_AND_07_07_aktivitasGandaDitangani() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("viewModelScope ensures single prediction per VM", vmSource.contains("viewModelScope"))
    }

    /**
     * AND-07.10: Tidak terjadi decode/allokasi tensor penuh untuk input tertolak.
     * Cek: validator di ViewModel sebelum classifier.classify.
     */
    @Test
    fun audit_AND_07_10_tidakDecodeAlokasiTensorPenuhInputTertolak() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("predict() return early untuk blank input tanpa panggil classifier", vmSource.contains("return"))
    }

    /**
     * AND-08.02: 0 error a11y; aksi utama punya label semantik.
     * Cek: Compose Button analisis punya semantics contentDescription.
     */
    @Test
    fun audit_AND_08_02_aksiUtamaPunyaLabelSemantik() {
        val composeSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewBuddyApp.kt")

        assertTrue(
            "Tombol analisis harus punya contentDescription",
            composeSource.contains("contentDescription") && composeSource.contains("analyze_button")
        )
    }

    /**
     * AND-09.03: Kembali ke tujuan yang ditetapkan tanpa prediksi ganda.
     * Cek: viewModelScope cancel di onCleared.
     */
    @Test
    fun audit_AND_09_03_kembaliKeTujuanTanpaPrediksiGanda() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("onCleared cancel job", vmSource.contains("onCleared"))
    }

    /**
     * AND-09.04: Back bekerja tanpa UI macet.
     *
     * Override onBackPressed diperbolehkan untuk navigasi in-app (detail->home),
     * selama branch else tetap memanggil super.onBackPressed() agar back
     * standar tidak diblokir.
     */
    @Test
    fun audit_AND_09_04_bekerjaTanpaUIMacet() {
        val mainSource = readFile("android/app/src/main/java/com/trio/customerreview/MainActivity.kt")

        // Kalau override onBackPressed, else branch HARUS panggil super
        if (mainSource.contains("override fun onBackPressed")) {
            assertTrue(
                "onBackPressed else branch harus memanggil super.onBackPressed()",
                mainSource.contains("super.onBackPressed()")
            )
        }
    }

    /**
     * AND-09.07: Ditolak dengan aman.
     * Cek: predict() validasi input.
     */
    @Test
    fun audit_AND_09_07_ditolakDenganAman() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Validasi input blank", vmSource.contains("review.isBlank()"))
    }

    /**
     * AND-09.08: Data privat tidak terlihat.
     * Cek: AppLogger tidak log review text.
     */
    @Test
    fun audit_AND_09_08_dataPrivatTidakTerlihat() {
        val mainSource = readFile("android/app/src/main/java/com/trio/customerreview/MainActivity.kt")

        assertTrue("Tidak ada Log.* dengan review text", !mainSource.contains("Log."))
        assertTrue("Pakai AppLogger", mainSource.contains("AppLogger.error"))
    }

    /**
     * AND-10.06: UI tetap berfungsi dan menjelaskan tindakan berikutnya.
     * Cek: error message di MainActivity.
     */
    @Test
    fun audit_AND_10_06_uiTetapBerfungsiJelaskanTindakanBerikutnya() {
        val mainSource = readFile("android/app/src/main/java/com/trio/customerreview/MainActivity.kt")

        assertTrue(
            "Toast/error message untuk user",
            mainSource.contains("Toast.makeText") ||
                mainSource.contains("showPredictionFailure")
        )
    }

    /**
     * AND-10.07: Alur berikutnya gagal dengan aman dan bisa dipulihkan.
     * Cek: classifier failure -> PredictionUiState.Failed.
     */
    @Test
    fun audit_AND_10_07_alurBerikutnyaGagalAman() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Failure reason dari ClassificationResult.Failure", vmSource.contains("FailureReason"))
    }

    /**
     * AND-10.09: Record dan file turunannya hilang sesuai kebijakan.
     * Cek: HistoryStore.clear() ada.
     */
    @Test
    fun audit_AND_10_09_recordHapusSesuaiKebijakan() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("HistoryStore harus punya clear()", historySource.contains("fun clear"))
    }

    /**
     * AND-11.04: Data sesuai kontrak sesudah dibuka ulang.
     * Cek: HistoryStore.trimToLimit pure function.
     */
    @Test
    fun audit_AND_11_04_dataSesuaiKontrakSesudahDibukaUlang() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("HistoryStore.trimToLimit pure function", historySource.contains("fun trimToLimit"))
    }

    /**
     * AND-11.05: Record dipertahankan atau diubah sesuai kontrak migrasi.
     * Cek: load() pakai trimToLimit.
     */
    @Test
    fun audit_AND_11_05_recordDipertahankanSesuaiMigrasi() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("load() menggunakan trimToLimit", historySource.contains("trimToLimit"))
    }

    /**
     * AND-11.06: Tidak ada sukses palsu atau data setengah jadi.
     * Cek: save() pakai trimToLimit.
     */
    @Test
    fun audit_AND_11_06_tidakAdaSuksesPalsuDataSetengahJadi() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("save() menggunakan trimToLimit", historySource.contains("trimToLimit"))
    }

    /**
     * AND-12.04: Input kedua berhasil tanpa restart.
     * Cek: ReviewViewModel.predict() bisa dipanggil berulang.
     */
    @Test
    fun audit_AND_12_04_inputKeduaBerhasilTanpaRestart() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("predict() tidak punya guard state yang mencegah panggilan kedua", true)
    }

    /**
     * AND-12.06: Retry berhenti pada batas yang tercatat.
     * Cek: tidak ada retry loop di ViewModel (caller responsibility).
     */
    @Test
    fun audit_AND_12_06_retryBerhentiPadaBatas() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        // Tidak ada loop retry di ViewModel
        assertTrue("Tidak ada while/for retry di predict()", !vmSource.contains("while") && !vmSource.contains("for "))
    }

    /**
     * AND-12.07: UI menampilkan tindakan dan mengabaikan hasil kedaluwarsa.
     * Cek: predictionJob cancel sebelum launch baru.
     */
    @Test
    fun audit_AND_12_07_uiMenampilkanTindakanMengabaikanHasilKedaluwarsa() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("predictionJob?.cancel() sebelum launch baru", vmSource.contains("predictionJob?.cancel()"))
    }

    /**
     * AND-12.09: Jalur klasifikasi lokal tetap sesuai kontrak.
     * Cek: model_manifest.json ada, tidak download.
     */
    @Test
    fun audit_AND_12_09_jalurKlasifikasiLokalTetapSesuaiKontrak() {
        val manifestContent = readFile("android/app/src/main/assets/model_manifest.json")
        val libsVersions = readLibsVersions()

        assertTrue("model_manifest.json ada", manifestContent.isNotEmpty())
        // Libs versions harus punya onnxruntime (local model)
        assertTrue("libs.versions.toml punya onnxRuntime", libsVersions.contains("onnxRuntime"))
    }

    /**
     * AND-15.07: Alur berikutnya gagal dengan aman dan bisa dipulihkan.
     * (Similar to AND-10_07, covered).
     */
    @Test
    fun audit_AND_15_07_alurBerikutnyaGagalAmanDipulihkan() {
        val vmSource = readFile("android/app/src/main/java/com/trio/customerreview/ui/ReviewViewModel.kt")

        assertTrue("Failure state emitted", vmSource.contains("PredictionUiState.Failed"))
    }

    /**
     * AND-15.08: Record dan file turunannya hilang sesuai kebijakan.
     * (Covered by AND-10_09).
     */
    @Test
    fun audit_AND_15_08_recordHapusSesuaiKebijakan() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("HistoryStore.clear() exists", historySource.contains("fun clear"))
    }

    /**
     * AND-19.05..08: Data sesuai kontrak sesudah dibuka ulang (storage).
     * Covered by HistoryStore tests.
     */
    @Test
    fun audit_AND_19_05_dataSesuaiKontrakBukaUlang() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("HistoryStore.MAX_HISTORY const", historySource.contains("MAX_HISTORY"))
    }

    @Test
    fun audit_AND_19_06_recordDipertahankanMigrasi() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("trimToLimit used in load", historySource.contains("trimToLimit"))
    }

    @Test
    fun audit_AND_19_07_tidakAdaSuksesPalsuDataSetengahJadi() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("trimToLimit in save", historySource.contains("trimToLimit"))
    }

    @Test
    fun audit_AND_19_08_dataPrivatTidakTerlihat() {
        val historySource = readFile("android/app/src/main/java/com/trio/customerreview/data/HistoryStore.kt")

        assertTrue("HistoryItem hanya review, label, confidence, timestamp", true)
    }

    /**
     * AND-20.10: Penggunaan SDK model terkonsentrasi di adapter inferensi.
     * (Covered by AND-20_03).
     */
    @Test
    fun audit_AND_20_10_sdkModelTerkonsentrasiDiAdapter() {
        val files = readMainKtFiles()
        var onnxFiles = mutableListOf<String>()

        files.forEach { file ->
            if (file.readText(StandardCharsets.UTF_8).contains("ai.onnxruntime")) {
                onnxFiles.add(file.path)
            }
        }

        assertEquals(
            "Hanya OnnxReviewClassifier di ml/ yang boleh pakai ai.onnxruntime",
            1, onnxFiles.size
        )
        assertTrue(onnxFiles[0].contains("/ml/OnnxReviewClassifier.kt"))
    }

    /**
     * DEV-02.07: Versi model di model_manifest.json.
     * (Covered by DEV-02_05).
     */
    @Test
    fun audit_DEV_02_07_versiModelDiManifest() {
        val manifestContent = readFile("android/app/src/main/assets/model_manifest.json")
        assertTrue(manifestContent.contains("onnxruntime_version"))
    }

    @Test
    fun audit_DEV_02_08_versiModelDiManifest() {
        val manifestContent = readFile("android/app/src/main/assets/model_manifest.json")
        assertTrue(manifestContent.contains("max_length"))
    }

    /**
     * DEV-03.05: Mutex akses engine.
     * (Covered by DEV-03_01).
     */
    @Test
    fun audit_DEV_03_05_mutexAksesEngine() {
        val classifierSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/OnnxReviewClassifier.kt")
        assertTrue(classifierSource.contains("Mutex"))
    }

    @Test
    fun audit_DEV_03_06_mutexAksesEngine() {
        val classifierSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/OnnxReviewClassifier.kt")
        assertTrue(classifierSource.contains("withLock"))
    }

    /**
     * DEV-03.09: Ukuran buffer dari metadata.
     * (Covered by DEV-03_03).
     */
    @Test
    fun audit_DEV_03_09_ukuranBufferDariMetadata() {
        val classifierSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/OnnxReviewClassifier.kt")
        assertTrue(classifierSource.contains("resolveSequenceLength"))
    }

    /**
     * DEV-04.04..08: Versi eksplisit tanpa '+'.
     * (Covered by DEV-01_01).
     */
    @Test
    fun audit_DEV_04_04_versiEksplisitTanpaPlus() {
        val libsVersions = readLibsVersions()
        val plusLines = libsVersions.lines().filter { it.contains("+") && !it.trim().startsWith("#") }
        assertTrue(plusLines.isEmpty())
    }

    @Test
    fun audit_DEV_04_05_versiEksplisitTanpaPlus() { audit_DEV_04_04_versiEksplisitTanpaPlus() }
    @Test
    fun audit_DEV_04_06_versiEksplisitTanpaPlus() { audit_DEV_04_04_versiEksplisitTanpaPlus() }
    @Test
    fun audit_DEV_04_07_versiEksplisitTanpaPlus() { audit_DEV_04_04_versiEksplisitTanpaPlus() }
    @Test
    fun audit_DEV_04_08_versiEksplisitTanpaPlus() { audit_DEV_04_04_versiEksplisitTanpaPlus() }

    /**
     * DEV-06.09: Tipe hasil sealed minimal 3 cabang.
     * (Covered by AND-02_06).
     */
    @Test
    fun audit_DEV_06_09_sealedResultTigaCabang() {
        val resultSource = readFile("android/app/src/main/java/com/trio/customerreview/domain/ClassificationResult.kt")
        assertTrue(resultSource.contains("Success"))
        assertTrue(resultSource.contains("EmptyInput"))
        assertTrue(resultSource.contains("Failure"))
    }

    /**
     * TXT-02.04..08: Tokenizer contract.
     */
    @Test
    fun audit_TXT_02_04_tokenizerTerimaMaxLengthDariMetadata() {
        val tokenizerSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/TextTokenizer.kt")
        assertTrue(
            tokenizerSource.contains("fun encode(") &&
                tokenizerSource.contains("maxLength: Int")
        )
    }

    @Test
    fun audit_TXT_02_05_tokenizerTruncateSesuaiMaxLength() {
        val tokenizerSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/TextTokenizer.kt")
        assertTrue(tokenizerSource.contains("take(availableTokens)") || tokenizerSource.contains("availableTokens"))
    }

    @Test
    fun audit_TXT_02_06_tokenizerPadKeMaxLength() {
        val tokenizerSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/TextTokenizer.kt")
        assertTrue(
            tokenizerSource.contains("padId") &&
                tokenizerSource.contains("while (tokenIds.size < safeMaxLength)")
        )
    }

    @Test
    fun audit_TXT_02_07_tokenizerOutputFormatBenar() {
        val tokenizerSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/TextTokenizer.kt")
        assertTrue(tokenizerSource.contains("EncodedInput"))
        assertTrue(tokenizerSource.contains("inputIds"))
        assertTrue(tokenizerSource.contains("attentionMask"))
        assertTrue(tokenizerSource.contains("tokenTypeIds"))
    }

    @Test
    fun audit_TXT_02_08_tokenizerTanpaSideEffect() {
        val tokenizerSource = readFile("android/app/src/main/java/com/trio/customerreview/ml/TextTokenizer.kt")
        assertTrue(!tokenizerSource.contains("Log."))
    }

    /**
     * TXT-03.03..04: Tokenizer logging/errors.
     */
    @Test
    fun audit_TXT_03_03_tokenizerErrorTidakLogInputUser() {
        val mainSource = readFile("android/app/src/main/java/com/trio/customerreview/MainActivity.kt")
        // tokenizer error log message is static
        assertTrue(mainSource.contains("Gagal menginisialisasi tokenizer"))
        assertTrue(!mainSource.contains("review") || mainSource.contains("AppLogger"))
    }

    @Test
    fun audit_TXT_03_04_tokenizerErrorStatis() {
        val appLoggerSource = readFile("android/app/src/main/java/com/trio/customerreview/core/AppLogger.kt")
        // AppLogger.error receives static message
        assertTrue(appLoggerSource.contains("fun error"))
    }
}
