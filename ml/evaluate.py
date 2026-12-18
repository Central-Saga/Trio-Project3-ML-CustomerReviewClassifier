#!/usr/bin/env python3
"""Evaluasi model pada split test + baseline pembanding.

Output:
- reports/metrics.json  (metrik test, confusion matrix, baseline)
- reports/predictions.csv (prediksi lengkap untuk semua id test)

Urutan label selalu mengikuti labels.txt = NEGATIF, POSITIF.
"""

from __future__ import annotations

import csv
import json
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from ml.common import (
    ARTIFACTS_DIR,
    LABELS,
    NUM_LABELS,
    REPORTS_DIR,
    encode_dataset,
    load_tokenizer,
    read_split,
    softmax,
    write_json,
)


def confusion(y_true: np.ndarray, y_pred: np.ndarray) -> np.ndarray:
    matrix = np.zeros((NUM_LABELS, NUM_LABELS), dtype=np.int64)
    for true, pred in zip(y_true, y_pred):
        matrix[int(true), int(pred)] += 1
    return matrix


def metrics_from_confusion(matrix: np.ndarray) -> dict:
    per_class = {}
    for idx, label in enumerate(LABELS):
        tp = int(matrix[idx, idx])
        fn = int(matrix[idx, :].sum() - tp)
        fp = int(matrix[:, idx].sum() - tp)
        support = int(matrix[idx, :].sum())
        precision = tp / (tp + fp) if (tp + fp) else 0.0
        recall = tp / (tp + fn) if (tp + fn) else 0.0
        f1 = (2 * precision * recall / (precision + recall)) if (precision + recall) else 0.0
        per_class[label] = {
            "precision": round(precision, 6),
            "recall": round(recall, 6),
            "f1": round(f1, 6),
            "support": support,
        }
    total = int(matrix.sum())
    accuracy = float(np.trace(matrix) / total) if total else 0.0
    macro_f1 = float(np.mean([per_class[label]["f1"] for label in LABELS]))
    macro_precision = float(np.mean([per_class[label]["precision"] for label in LABELS]))
    macro_recall = float(np.mean([per_class[label]["recall"] for label in LABELS]))
    return {
        "accuracy": round(accuracy, 6),
        "macro_precision": round(macro_precision, 6),
        "macro_recall": round(macro_recall, 6),
        "macro_f1": round(macro_f1, 6),
        "per_class": per_class,
        "support": total,
    }


def main() -> None:
    tokenizer = load_tokenizer()
    test_rows = read_split("test")
    X_test, y_test = encode_dataset(tokenizer, test_rows)

    artifact = np.load(ARTIFACTS_DIR / "model.npz")
    W, b = artifact["W"], artifact["b"]

    logits = X_test @ W + b
    probabilities = softmax(logits)
    y_pred = probabilities.argmax(axis=1)
    confidence = probabilities.max(axis=1)

    matrix = confusion(y_test, y_pred)
    result = metrics_from_confusion(matrix)

    # Baseline: majority class pada train split
    train_rows = read_split("train")
    train_labels = [int(r["label"]) for r in train_rows]
    majority = int(np.bincount(train_labels, minlength=NUM_LABELS).argmax())
    baseline_pred = np.full_like(y_test, majority)
    baseline_metrics = metrics_from_confusion(confusion(y_test, baseline_pred))

    payload = {
        "schema_version": "1.0",
        "split": "test",
        "label_order": LABELS,
        "num_samples": len(test_rows),
        "metrics": result,
        "confusion_matrix": matrix.tolist(),
        "baseline_majority_class": {
            "majority_label_id": majority,
            "majority_label_name": LABELS[majority],
            "metrics": baseline_metrics,
        },
        "thresholds": {
            "min_accuracy": 0.60,
            "min_macro_f1": 0.60,
        },
        "threshold_met": result["accuracy"] >= 0.60 and result["macro_f1"] >= 0.60,
    }
    write_json(REPORTS_DIR / "metrics.json", payload)
    print(json.dumps(payload["metrics"], indent=2))

    # Predictions CSV: semua id test harus ada
    out_path = REPORTS_DIR / "predictions.csv"
    with out_path.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.writer(handle)
        writer.writerow(["id", "label", "predicted_label", "predicted_label_name", "confidence", "correct"])
        for row, pred, conf, true in zip(test_rows, y_pred, confidence, y_test):
            writer.writerow(
                [
                    row["id"],
                    int(true),
                    int(pred),
                    LABELS[int(pred)],
                    f"{float(conf):.6f}",
                    "true" if int(pred) == int(true) else "false",
                ]
            )
    print(f"Predictions written: {out_path} ({len(test_rows)} rows)")


if __name__ == "__main__":
    main()
