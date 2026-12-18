# Customer Review Classification

Aplikasi Android untuk klasifikasi sentimen review pelanggan Indonesia (positif/negatif) menggunakan IndoBERT dan ONNX Runtime.

Inferensi berjalan **lokal di perangkat Android** setelah aplikasi dan model di-install. Tidak butuh API FastAPI untuk prediksi sentimen.

---

## Fitur

- Klasifikasi review pelanggan menjadi sentimen **Positif** atau **Negatif**.
- Tampilkan sentimen prediksi dan **confidence score**.
- Model IndoBERT diekspor ke ONNX dan dikwantisasi ke INT8.
- Inferensi sentimen berjalan **lokal di perangkat Android**.
- Hasil prediksi ditampilkan melalui fitur analisis aplikasi.

---

## Prasyarat

### Android (Build & Jalankan Aplikasi)
- **Android Studio** (Koala 2024.1.1 atau lebih baru)
- **Android SDK** API level 36 (compileSdk 36), minSdk 24
- **JDK 17** (Gradle toolchain 17)
- **Git** + **Git LFS** (untuk model IndoBERT 120 MB)
  ```bash
  git lfs install
  git lfs pull
  ```
- Perangkat/emulator Android API 24+

### Python (Pipeline ML: data, latih, evaluasi, ekspor kontrak)
- **Python 3.10+** (venv direkomendasikan)
- Dependencies di `requirements.txt` (pinned `==`):
  ```bash
  python -m venv ml-venv
  ml-venv/bin/pip install -r requirements.txt
  ```

---

## Build

### Android (Gradle)
```bash
# Linux/macOS (dari root repo)
cd android
./gradlew assembleDebug

# Windows PowerShell
Set-Location android
.\gradlew.bat assembleDebug
```
Output APK: `android/app/build/outputs/apk/debug/app-debug.apk`

Install ke device/emulator:
```bash
./gradlew installDebug
```

### Python ML Pipeline (reproduksi kontrak `ml-contract/`)
```bash
# 1. Aktifkan venv & install deps
python -m venv ml-venv
ml-venv/bin/pip install -r requirements.txt

# 2. Generate split data (data/splits/{train,val,test}.csv)
ml-venv/bin/python -m ml.prepare

# 3. Latih model baseline + simpan history (reports/history.json)
ml-venv/bin/python -m ml.train

# 4. Evaluasi pada test split + baseline comparison (reports/metrics.json, predictions.csv)
ml-venv/bin/python -m ml.evaluate

# 5. Ekspor ONNX + manifest + golden cases + labels + tokenizer config (ml-contract/)
ml-venv/bin/python -m ml.export
```

Output kontrak (`ml-contract/`):
- `model.onnx` — model baseline ringan (signature sama dengan model produksi)
- `model_manifest.json` — manifest lengkap (hash, shape, dtype, semantik, preprocessing, thresholds)
- `labels.txt` — urutan label (baris 1 = id 0)
- `tokenizer/config.json` + `vocab.txt` — konfigurasi tokenizer WordPiece
- `golden/cases.jsonl` — kasus golden dengan `expected_output` untuk validasi kontrak

---

## Test

### Unit Test Android
```bash
cd android
./gradlew testDebugUnitTest
```
83 test lulus (mencakup ML contract, tokenizer, ViewModel, HistoryStore).

### Validasi Kontrak ML (Python)
```bash
# Cek manifest & file ML-contract
ls ml-contract/ && sha256sum ml-contract/model.* ml-contract/labels.txt

# Cek model card & dataset card
python -c "import json;print(json.load(open('ml/model_card.json')).keys())"
python -c "import json;print(json.load(open('ml/dataset_card.json')).keys())"

# Cek split CSV
head -3 data/splits/test.csv

# Cek history loss (ML-06.07: val_loss akhir ≤ 1.5× minimum, no NaN/Inf)
python -c "import json;h=json.load(open('reports/history.json'));print('ratio:', h['final_val_loss']/h['min_val_loss'])"
```

---

## Demo

Lihat [`docs/demo-scenario.md`](docs/demo-scenario.md) untuk alur demonstrasi, contoh review, ringkasan ML, dan checklist demo.

### Skenario Cepat
1. Buka aplikasi di emulator/device.
2. Masukkan review contoh:
   - **Positif**: `"Saya sangat puas dengan produk ini. Kualitas premium dan pengiriman cepat."`
   - **Negatif**: `"Saya kecewa. Produk rusak saat sampai dan tidak ada respon CS."`
3. Tekan **Analisis** → lihat sentimen + confidence.
4. Lihat riwayat prediksi di tab **Riwayat**.

Screenshot:
| Positif | Negatif |
|---------|---------|
| ![Positif](docs/screenshots/02-positive-prediction.png) | ![Negatif](docs/screenshots/03-negative-prediction.png) |

---

## Lisensi

Kode sumber: **Apache-2.0** (lihat `LICENSE` atau header file).

### Aset & Dependensi Pihak Ketiga
Detail lengkap di [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

| Komponen | Lisensi | Catatan |
|---|---|---|
| IndoBERT base (`indobenchmark/indobert-base-p1`) | Apache-2.0 | Bobot pretrained; model produksi INDONESIA |
| ONNX Runtime Android | MIT | `android/app/build.gradle.kts` dependency |
| AndroidX / Jetpack libraries | Apache-2.0 | Core, Lifecycle, Material, Compose (jika dipakai) |
| Kotlin stdlib | Apache-2.0 | Bundled via Gradle |
| Python: numpy, scikit-learn, scipy, onnx, onnxruntime, tokenizers | BSD / Apache-2.0 / MIT | `requirements.txt` (pinned) |

---

## Struktur Proyek

```text
CustomerReviewClassifier/
+-- android/
|   +-- app/
|   |   +-- src/main/
|   |   |   +-- assets/
|   |   |   |   +-- model.onnx                # Model IndoBERT INT8 (Git LFS)
|   |   |   |   +-- config.json
|   |   |   |   +-- deployment_info.json
|   |   |   |   +-- labels.json
|   |   |   |   +-- tokenizer.json
|   |   |   |   +-- tokenizer_config.json
|   |   |   |   +-- special_tokens_map.json
|   |   |   |   +-- vocab.txt
|   |   |   +-- java/com/trio/customerreview/
|   |   |       +-- core/AppLogger.kt
|   |   |       +-- di/ClassifierModule.kt
|   |   |       +-- di/RepositoryModule.kt
|   |   |       +-- di/DispatcherModule.kt
|   |   |       +-- di/Qualifiers.kt
|   |   |       +-- domain/ClassificationResult.kt
|   |   |       +-- domain/HistoryItem.kt
|   |   |       +-- domain/HistoryRepository.kt
|   |   |       +-- domain/ReviewRepository.kt
|   |   |       +-- data/HistoryStore.kt
|   |   |       +-- data/HistoryRepositoryImpl.kt
|   |   |       +-- data/ReviewRepositoryImpl.kt
|   |   |       +-- data/SettingsStore.kt
|   |   |       +-- ml/OnnxReviewClassifier.kt
|   |   |       +-- ml/TextTokenizer.kt
|   |   |       +-- ml/ReviewClassifier.kt
|   |   |       +-- ui/ReviewBuddyApp.kt
|   |   |       +-- ui/ReviewViewModel.kt
|   |   |       +-- ui/HistoryViewModel.kt
|   |   |       +-- CustomerReviewApplication.kt
|   |   |       +-- MainActivity.kt
|   |   +-- build.gradle.kts
|   +-- gradle/libs.versions.toml
|   +-- settings.gradle.kts
|   +-- build.gradle.kts
+-- ml/
|   +-- common.py
|   +-- prepare.py
|   +-- train.py
|   +-- evaluate.py
|   +-- export.py
|   +-- model_card.json
|   +-- dataset_card.json
|   +-- artifacts/model.npz
+-- ml-contract/
|   +-- model.onnx
|   +-- model_manifest.json
|   +-- labels.txt
|   +-- tokenizer/config.json
|   +-- tokenizer/vocab.txt
|   +-- golden/cases.jsonl
+-- data/splits/
|   +-- train.csv
|   +-- val.csv
|   +-- test.csv
+-- reports/
|   +-- history.json
|   +-- metrics.json
|   +-- predictions.csv
+-- ml_training/notebooks/
|   +-- customer_review_classification_ml_pipeline.ipynb
+-- docs/
|   +-- demo-scenario.md
|   +-- screenshots/
+-- requirements.txt
+-- THIRD_PARTY_NOTICES.md
+-- LICENSE
+-- README.md
```

---

## Repositori

[Central-Saga/Trio-Project3-ML-CustomerReviewClassifier](https://github.com/Central-Saga/Trio-Project3-ML-CustomerReviewClassifier)
