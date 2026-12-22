#!/usr/bin/env python3
"""Ekspor model terlatih ke ONNX + bangun paket kontrak ML (`ml-contract/`).

Output:
- ml-contract/model.onnx           signature: input_ids/attention_mask/token_type_ids -> logits
- ml-contract/model_manifest.json  manifest lengkap (hash, shape, dtype, semantik)
- ml-contract/labels.txt           urutan label (baris 1 = id 0)
- ml-contract/tokenizer/config.json + vocab.txt
- ml-contract/golden/cases.jsonl   kasus golden dengan expected_output

Model kontrak sengaja ringan dan reproducible supaya bisa direproduksi dari nol
tanpa Git LFS. Model produksi IndoBERT (INT8) tetap dipakai aplikasi Android dan
digest-nya dicatat di manifest pada field `production_model`.
"""

from __future__ import annotations

import json
import shutil
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from ml.common import (
    ARTIFACTS_DIR,
    ASSETS_DIR,
    BUCKET_OFFSET,
    CONTRACT_DIR,
    FEATURE_DIM,
    GOLDEN_DIR,
    LABELS,
    MAX_LENGTH,
    NUM_LABELS,
    ROOT as REPO_ROOT,
    TOKENIZER_DIR,
    encode_text,
    load_tokenizer,
    preprocessing_version,
    read_split,
    round_float,
    sha256_file,
    write_json,
)

OPSET = 17
TOLERANCE_ABS = 1e-5
TOLERANCE_REL = 1e-5

PRODUCTION_MODEL_SHA256 = "cf753ff89b5e62e79970e78ae72eaa26458da0d404931d0a3772fa628e89bded"
PRODUCTION_MODEL_SIZE = 125654812


def build_onnx(W: np.ndarray, b: np.ndarray, feature_dim: int, num_labels: int) -> bytes:
    """Bangun graph ONNX yang mereplikasi logits = mean_t(W[bucket(t)]) + bias."""
    import onnx
    from onnx import TensorProto, helper, numpy_helper

    inputs = [
        helper.make_tensor_value_info("input_ids", TensorProto.INT64, ["batch_size", "sequence_length"]),
        helper.make_tensor_value_info("attention_mask", TensorProto.INT64, ["batch_size", "sequence_length"]),
        helper.make_tensor_value_info("token_type_ids", TensorProto.INT64, ["batch_size", "sequence_length"]),
    ]
    outputs = [helper.make_tensor_value_info("logits", TensorProto.FLOAT, ["batch_size", num_labels])]

    w_init = numpy_helper.from_array(np.ascontiguousarray(W.astype(np.float32)), "W")
    b_init = numpy_helper.from_array(np.ascontiguousarray(b.astype(np.float32)), "b")
    offset_init = numpy_helper.from_array(
        np.array([BUCKET_OFFSET], dtype=np.int64), "bucket_offset"
    )
    dim_init = numpy_helper.from_array(np.array([feature_dim], dtype=np.int64), "feature_dim")
    axes_one = numpy_helper.from_array(np.array([1], dtype=np.int64), "axes_one")
    axes_two = numpy_helper.from_array(np.array([2], dtype=np.int64), "axes_two")
    eps_init = numpy_helper.from_array(np.array([1e-9], dtype=np.float32), "eps")

    nodes = [
        helper.make_node("Mul", ["token_type_ids", "bucket_offset"], ["type_offset"], name="type_offset"),
        helper.make_node("Add", ["input_ids", "type_offset"], ["combined"], name="combined"),
        helper.make_node("Mod", ["combined", "feature_dim"], ["indices"], name="bucket_mod", fmod=0),
        helper.make_node("Gather", ["W", "indices"], ["embedded"], name="gather_w", axis=0),
        helper.make_node("Cast", ["attention_mask"], ["mask_f"], name="cast_mask", to=TensorProto.FLOAT),
        helper.make_node("Unsqueeze", ["mask_f", "axes_two"], ["mask_3d"], name="unsqueeze_mask"),
        helper.make_node("Mul", ["embedded", "mask_3d"], ["weighted"], name="apply_mask"),
        helper.make_node("ReduceSum", ["weighted", "axes_one"], ["summed"], name="sum_tokens", keepdims=0),
        helper.make_node("ReduceSum", ["mask_f", "axes_one"], ["count"], name="count_tokens", keepdims=1),
        helper.make_node("Clip", ["count", "eps"], ["count_safe"], name="clip_count"),
        helper.make_node("Div", ["summed", "count_safe"], ["mean_pooled"], name="mean_pool"),
        helper.make_node("Add", ["mean_pooled", "b"], ["logits"], name="add_bias"),
    ]

    graph = helper.make_graph(
        nodes,
        "customer_review_sentiment_linear",
        inputs,
        outputs,
        initializer=[w_init, b_init, offset_init, dim_init, axes_one, axes_two, eps_init],
    )
    model = helper.make_model(
        graph,
        opset_imports=[helper.make_opsetid("", OPSET)],
        producer_name="trioml-ml-export",
        doc_string="Linear sentiment classifier over WordPiece token bucket features.",
    )
    model.ir_version = 9
    onnx.checker.check_model(model)
    return model.SerializeToString()


def choose_golden_rows(rows: list[dict], per_class: int = 3) -> list[dict]:
    """Pilih kasus golden: minimal satu per kelas, kelas hasil prediksi = label."""
    artifact = np.load(ARTIFACTS_DIR / "model.npz")
    W, b = artifact["W"], artifact["b"]
    tokenizer = load_tokenizer()

    from ml.common import feature_vector, softmax

    chosen: list[dict] = []
    counts = {label: 0 for label in range(NUM_LABELS)}
    for row in rows:
        label = int(row["label"])
        if counts[label] >= per_class:
            continue
        ids, mask, types = encode_text(tokenizer, row["template"], MAX_LENGTH)
        vector = feature_vector(ids, types, mask)
        logits = vector @ W + b
        pred = int(softmax(logits).argmax())
        if pred != label:
            continue
        counts[label] += 1
        chosen.append({"row": row, "ids": ids, "mask": mask, "types": types})
        if all(counts[label] >= per_class for label in counts):
            break
    return chosen


def main() -> None:
    CONTRACT_DIR.mkdir(parents=True, exist_ok=True)
    GOLDEN_DIR.mkdir(parents=True, exist_ok=True)
    TOKENIZER_DIR.mkdir(parents=True, exist_ok=True)

    artifact = np.load(ARTIFACTS_DIR / "model.npz")
    W, b = artifact["W"], artifact["b"]
    feature_dim = int(artifact["feature_dim"])
    num_labels = int(artifact["num_labels"])
    seed = int(artifact["seed"])

    print("Building ONNX graph...")
    model_bytes = build_onnx(W, b, feature_dim, num_labels)
    model_path = CONTRACT_DIR / "model.onnx"
    model_path.write_bytes(model_bytes)
    print(f"Model written: {model_path} ({len(model_bytes)} bytes)")

    # Verifikasi signature + parity dengan numpy
    import onnxruntime as ort

    session = ort.InferenceSession(str(model_path), providers=["CPUExecutionProvider"])
    print("Inputs :", [(i.name, i.type, i.shape) for i in session.get_inputs()])
    print("Outputs:", [(o.name, o.type, o.shape) for o in session.get_outputs()])

    tokenizer = load_tokenizer()
    test_rows = read_split("test")
    golden = choose_golden_rows(test_rows, per_class=3)

    from ml.common import feature_vector, softmax

    golden_path = GOLDEN_DIR / "cases.jsonl"
    with golden_path.open("w", encoding="utf-8") as handle:
        for case_id, case in enumerate(golden, start=1):
            ids = case["ids"]
            mask = case["mask"]
            types = case["types"]
            length = len(ids)
            ort_inputs = {
                "input_ids": np.asarray([ids], dtype=np.int64),
                "attention_mask": np.asarray([mask], dtype=np.int64),
                "token_type_ids": np.asarray([types], dtype=np.int64),
            }
            ort_logits = session.run(["logits"], ort_inputs)[0][0]

            vector = feature_vector(ids, types, mask)
            numpy_logits = vector @ W + b
            np.testing.assert_allclose(ort_logits, numpy_logits, atol=TOLERANCE_ABS, rtol=TOLERANCE_REL)

            probabilities = softmax(numpy_logits)
            predicted = int(probabilities.argmax())
            record = {
                "id": case_id,
                "text": case["row"]["template"],
                "label_id": int(case["row"]["label"]),
                "label": LABELS[int(case["row"]["label"])],
                "input_ids": ids,
                "attention_mask": mask,
                "token_type_ids": types,
                "sequence_length": length,
                "expected_output": {
                    "name": "logits",
                    "dtype": "float32",
                    "shape": [1, num_labels],
                    "values": [round_float(float(v)) for v in numpy_logits],
                },
                "expected_label_id": predicted,
                "expected_label": LABELS[predicted],
                "probability": [round_float(float(v)) for v in probabilities],
            }
            handle.write(json.dumps(record, ensure_ascii=False) + "\n")

    print(f"Golden cases written: {golden_path} ({len(golden)} cases)")

    # labels.txt
    labels_path = CONTRACT_DIR / "labels.txt"
    labels_path.write_text("\n".join(LABELS) + "\n", encoding="utf-8")

    # tokenizer config + vocab
    shutil.copyfile(ASSETS_DIR / "vocab.txt", TOKENIZER_DIR / "vocab.txt")
    tokenizer_config = json.loads((ASSETS_DIR / "tokenizer_config.json").read_text(encoding="utf-8"))
    tokenizer_config.update(
        {
            "contract": "ml-contract/tokenizer/config.json",
            "vocab_file": "vocab.txt",
            "vocab_sha256": sha256_file(TOKENIZER_DIR / "vocab.txt"),
            "max_length": MAX_LENGTH,
            "truncation": "longest_first",
            "padding": False,
            "text_preprocessing": {
                "lowercase": True,
                "strip_accents": False,
                "collapse_whitespace": True,
                "handle_chinese_chars": True,
            },
        }
    )
    write_json(TOKENIZER_DIR / "config.json", tokenizer_config)

    metrics_path = REPO_ROOT / "reports" / "metrics.json"
    metrics = json.loads(metrics_path.read_text(encoding="utf-8")) if metrics_path.exists() else {}

    manifest = {
        "schema_version": "1.0",
        "model_name": "Customer Review Sentiment Linear Baseline",
        "model_version": "1.0.0",
        "task": "binary_sentiment_classification",
        "language": "id",
        "model": {
            "path": "model.onnx",
            "format": "ONNX",
            "opset": OPSET,
            "sha256": sha256_file(model_path),
            "size_bytes": model_path.stat().st_size,
            "framework": "numpy (SGD logistic regression)",
            "deterministic": True,
            "reproducible_command": "python -m ml.prepare && python -m ml.train && python -m ml.export",
            "seed": seed,
        },
        "inputs": [
            {
                "name": "input_ids",
                "dtype": "int64",
                "shape": ["batch_size", "sequence_length"],
                "layout": "[batch, sequence]",
                "description": "WordPiece token id dari tokenizer kontrak",
            },
            {
                "name": "attention_mask",
                "dtype": "int64",
                "shape": ["batch_size", "sequence_length"],
                "layout": "[batch, sequence]",
                "description": "1 untuk token aktif, 0 untuk padding",
            },
            {
                "name": "token_type_ids",
                "dtype": "int64",
                "shape": ["batch_size", "sequence_length"],
                "layout": "[batch, sequence]",
                "description": "0 untuk satu segmen teks",
            },
        ],
        "outputs": [
            {
                "name": "logits",
                "dtype": "float32",
                "shape": ["batch_size", 2],
                "layout": "[batch, label]",
                "semantics": "logit mentah; probabilitas = softmax(logits), urutan label mengikuti labels.txt",
                "postprocessing": "argmax logits -> label id; softmax(logits) -> confidence",
            }
        ],
        "labels": {
            "order": LABELS,
            "file": "labels.txt",
            "sha256": sha256_file(labels_path),
            "num_labels": NUM_LABELS,
            "label_ids": {str(i): name for i, name in enumerate(LABELS)},
            "semantics": "label id = index baris di labels.txt (0-based)",
        },
        "preprocessing": {
            "version": preprocessing_version(),
            "tokenizer": {
                "type": "BertTokenizer",
                "wordpiece": True,
                "do_lower_case": True,
                "max_length": MAX_LENGTH,
                "truncation": "longest_first",
                "config_path": "tokenizer/config.json",
                "vocab_path": "tokenizer/vocab.txt",
                "vocab_sha256": sha256_file(TOKENIZER_DIR / "vocab.txt"),
                "special_tokens": {
                    "[PAD]": 0,
                    "[UNK]": 1,
                    "[CLS]": 2,
                    "[SEP]": 3,
                    "[MASK]": 4,
                },
            },
            "text": {
                "strip": True,
                "collapse_whitespace": True,
                "lowercase": True,
                "strip_accents": False,
                "max_characters": 4096,
            },
            "feature": {
                "kind": "token_bucket_mean",
                "bucket_offset": BUCKET_OFFSET,
                "feature_dim": feature_dim,
                "formula": "bucket(t) = (input_ids[t] + bucket_offset * token_type_ids[t]) % feature_dim",
                "pooling": "attention_mask weighted mean",
            },
        },
        "golden": {
            "path": "golden/cases.jsonl",
            "count": len(golden),
            "tolerance": {"atol": TOLERANCE_ABS, "rtol": TOLERANCE_REL},
            "field": "expected_output.values",
            "per_class_coverage": {
                LABELS[i]: sum(1 for c in golden if int(c["row"]["label"]) == i) for i in range(NUM_LABELS)
            },
        },
        "metrics": metrics.get("metrics", {}),
        "thresholds": {
            "min_accuracy": 0.60,
            "min_macro_f1": 0.60,
            "max_val_loss_ratio": 1.5,
        },
        "production_model": {
            "name": "IndoBERT Customer Review Sentiment",
            "base_model": "indobenchmark/indobert-base-p1",
            "path": "../android/app/src/main/assets/model.onnx",
            "format": "ONNX",
            "quantization": "INT8 Dynamic Quantization",
            "sha256": PRODUCTION_MODEL_SHA256,
            "size_bytes": PRODUCTION_MODEL_SIZE,
            "storage": "git-lfs",
            "max_length": MAX_LENGTH,
            "labels": LABELS,
            "note": (
                "Model produksi dipakai aplikasi Android. Model kontrak di ml-contract/ "
                "adalah baseline ringan dengan signature ONNX identik agar paket kontrak "
                "dapat direproduksi tanpa unduhan model besar."
            ),
        },
    }
    write_json(CONTRACT_DIR / "model_manifest.json", manifest)
    print(f"Manifest written: {CONTRACT_DIR / 'model_manifest.json'}")


if __name__ == "__main__":
    main()
