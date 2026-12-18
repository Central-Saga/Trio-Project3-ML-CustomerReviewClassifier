# Third-Party Notices

Repo ini memakai perangkat lunak, model, dan data dari pihak ketiga.
Dokumen ini mencantumkan lisensi tiap komponen.

---

## Model Machine Learning

### IndoBERT — `indobenchmark/indobert-base-p1`
- **Lisensi:** Apache License 2.0
- **Sumber:** https://huggingface.co/indobenchmark/indobert-base-p1
- **Dipakai sebagai:** basis model untuk fine-tuning klasifikasi sentimen review Indonesia.
- **Artefak turunan:** `android/app/src/main/assets/model.onnx` (ONNX INT8 dynamic quantization).
  - SHA-256: `cf753ff89b5e62e79970e78ae72eaa26458da0d404931d0a3772fa628e89bded`
  - Ukuran: 125,654,812 byte
- **Penyimpanan:** Git LFS.

### Tokenizer BERT WordPiece (`vocab.txt`, `tokenizer.json`)
- **Lisensi:** Apache License 2.0
- **Sumber:** vocabulary IndoBERT / BERT base uncased.
- **Artefak:** `android/app/src/main/assets/vocab.txt`, `android/app/src/main/assets/tokenizer.json`,
  `ml-contract/tokenizer/vocab.txt`.

---

## Library Android / JVM

| Komponen | Lisensi | Pemakaian |
|---|---|---|
| ONNX Runtime for Android (`com.microsoft.onnxruntime:onnxruntime-android`) | MIT | Inferensi ONNX di perangkat |
| Kotlin Standard Library | Apache-2.0 | Bahasa aplikasi |
| AndroidX Core | Apache-2.0 | `androidx.core:core-ktx` |
| AndroidX Lifecycle (ViewModel, Runtime) | Apache-2.0 | `androidx.lifecycle:lifecycle-*` |
| AndroidX Activity | Apache-2.0 | `androidx.activity:activity-ktx` |
| AndroidX AppCompat | Apache-2.0 | `androidx.appcompat:appcompat` |
| AndroidX ConstraintLayout | Apache-2.0 | Layout XML aplikasi |
| Google Material Components | Apache-2.0 | `com.google.android.material:material` |
| kotlinx.coroutines | Apache-2.0 | Konkurensi |
| JUnit 4 | Eclipse Public License 1.0 | Unit test |
| AndroidX Test / Espresso | Apache-2.0 | Instrumented test |

Versi tepat tercatat di `android/gradle/libs.versions.toml`.

---

## Library Python

| Komponen | Lisensi | Versi |
|---|---|---|
| numpy | BSD-3-Clause | 2.5.5 |
| scikit-learn | BSD-3-Clause | 1.10.0 |
| scipy | BSD-3-Clause | 1.18.1 |
| onnx | Apache-2.0 | 1.23.2 |
| onnxruntime | MIT | 1.32.0 |
| tokenizers | Apache-2.0 | 1.0.0 |

Versi dipin dengan `==` di `requirements.txt`.

---

## Data

Dataset split yang di-commit (`data/splits/*.csv`) dibuat sendiri oleh repo ini
dari template review Indonesia sintetis (`ml/prepare.py`), lisensi Apache-2.0.
Tidak memuat data pihak ketiga, nama, email, nomor telepon, atau ID akun.

Notebook eksperimen (`ml_training/notebooks/customer_review_classification_ml_pipeline.ipynb`)
mengacu dataset `labeledReview.datasetFix.json` yang **tidak** disertakan di repo ini
karena repo tidak memiliki hak distribusi atas data tersebut.

---

## Lisensi Kode Repo

Kode sumber repo ini berlisensi **Apache License 2.0**.
Lihat file `LICENSE` untuk teks lengkap.
