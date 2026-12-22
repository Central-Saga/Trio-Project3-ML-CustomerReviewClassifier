#!/usr/bin/env python3
"""
Evaluasi model ONNX di ml-contract/ atas split test.
Output: CSV prediksi id,label,pred,score (id, label asli, label prediksi, confidence).
"""

from __future__ import annotations

import argparse
import csv
import sys
from pathlib import Path

import numpy as np

# Allow imports from ml.common when run as script
ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from ml.common import (
    CONTRACT_DIR,
    LABELS,
    MAX_LENGTH,
    load_tokenizer,
    read_split,
)


def softmax(x: np.ndarray) -> np.ndarray:
    e = np.exp(x - np.max(x, axis=-1, keepdims=True))
    return e / e.sum(axis=-1, keepdims=True)


def main() -> int:
    parser = argparse.ArgumentParser(description="Evaluate ONNX model on test split")
    parser.add_argument("--model", required=True, help="Path to ONNX model")
    parser.add_argument("--split", default="test", help="Split name (train/val/test)")
    parser.add_argument("--out", required=True, help="Output CSV path")
    args = parser.parse_args()

    # Load tokenizer
    tokenizer = load_tokenizer()

    # Load test split
    rows = read_split(args.split)
    if not rows:
        print(f"[evaluate] Split '{args.split}' kosong", file=sys.stderr)
        return 1

    # Load ONNX session
    import onnxruntime as ort

    session = ort.InferenceSession(args.model)

    input_names = [inp.name for inp in session.get_inputs()]
    output_name = session.get_outputs()[0].name

    # Process each row
    out_rows = []
    for row in rows:
        text = row["template"]
        label = int(row["label"])

        # Tokenize
        ids, mask, types = tokenizer.encode_text(text, MAX_LENGTH)

        ort_inputs = {
            "input_ids": np.asarray([ids], dtype=np.int64),
            "attention_mask": np.asarray([mask], dtype=np.int64),
            "token_type_ids": np.asarray([types], dtype=np.int64),
        }

        logits = session.run([output_name], ort_inputs)[0][0]
        probs = softmax(logits)
        pred = int(probs.argmax())
        confidence = float(probs.max())

        out_rows.append({
            "id": row["id"],
            "label": label,
            "pred": pred,
            "score": confidence,
        })

    # Write CSV
    Path(args.out).parent.mkdir(parents=True, exist_ok=True)
    with Path(args.out).open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=["id", "label", "pred", "score"])
        writer.writeheader()
        writer.writerows(out_rows)

    print(f"[evaluate] Written {len(out_rows)} predictions to {args.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
