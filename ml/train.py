#!/usr/bin/env python3
"""Latih model linear ringan (logistic regression) atas fitur bucket WordPiece.

Model: logits = X @ W + b
- X: [N, FEATURE_DIM] rata-rata fitur bucket per sampel (dilakukan di common)
- W: [FEATURE_DIM, NUM_LABELS], b: [NUM_LABELS]
- Loss: cross-entropy (log loss) + L2 regularisasi
- Optimizer: SGD dengan learning rate decay
- History val_loss disimpan ke reports/history.json untuk audit ML-06.07
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

import numpy as np

# Pastikan root di sys.path agar `from ml.common import ...` jalan saat dijalankan
# sebagai script `python ml/train.py` maupun modul `python -m ml.train`
ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from ml.common import (
    ARTIFACTS_DIR,
    FEATURE_DIM,
    NUM_LABELS,
    REPORTS_DIR,
    SEED,
    encode_dataset,
    load_tokenizer,
    log_loss,
    read_split,
    round_floats_in_dict,
    set_seed,
    write_json,
)

EPOCHS = 40
LR = 0.05
LR_DECAY = 0.95
L2 = 1e-4
EARLY_STOP_PATIENCE = 8


def train() -> dict:
    rng = set_seed(SEED)
    tokenizer = load_tokenizer()

    train_rows = read_split("train")
    val_rows = read_split("val")

    X_train, y_train = encode_dataset(tokenizer, train_rows)
    X_val, y_val = encode_dataset(tokenizer, val_rows)

    # Weight initialization
    W = np.random.default_rng(SEED).normal(0.0, 0.01, size=(FEATURE_DIM, NUM_LABELS)).astype(np.float32)
    b = np.zeros(NUM_LABELS, dtype=np.float32)

    best_val = float("inf")
    best_W, best_b = W.copy(), b.copy()
    patience = 0
    lr = LR
    history: list[dict] = []

    for epoch in range(1, EPOCHS + 1):
        # Shuffle
        indices = np.arange(len(X_train))
        rng.shuffle(indices)
        X_train = X_train[indices]
        y_train = y_train[indices]

        # Mini-batch SGD (batch size 32)
        batch_size = 32
        for start in range(0, len(X_train), batch_size):
            xb = X_train[start : start + batch_size]
            yb = y_train[start : start + batch_size]

            logits = xb @ W + b  # [B, 2]
            probs = np.exp(logits - logits.max(axis=1, keepdims=True))
            probs /= probs.sum(axis=1, keepdims=True)

            # Gradient cross-entropy + L2
            grad_logits = probs
            grad_logits[np.arange(len(yb)), yb] -= 1.0
            grad_logits /= len(yb)

            grad_W = xb.T @ grad_logits + L2 * W
            grad_b = grad_logits.sum(axis=0)

            W -= lr * grad_W
            b -= lr * grad_b

        # Validation
        val_logits = X_val @ W + b
        val_loss = log_loss(val_logits, y_val)
        train_logits = X_train @ W + b
        train_loss = log_loss(train_logits, y_train)

        history.append(
            {
                "epoch": epoch,
                "train_loss": float(train_loss),
                "val_loss": float(val_loss),
            }
        )

        print(f"Epoch {epoch:2d} | train_loss={train_loss:.4f} | val_loss={val_loss:.4f} | lr={lr:.4f}")

        if val_loss < best_val - 1e-6:
            best_val = val_loss
            best_W, best_b = W.copy(), b.copy()
            patience = 0
        else:
            patience += 1
            if patience >= EARLY_STOP_PATIENCE:
                print(f"Early stopping at epoch {epoch} (patience {EARLY_STOP_PATIENCE})")
                break

        lr *= LR_DECAY

    # Restore best
    W, b = best_W, best_b

    # Final validation
    val_logits = X_val @ W + b
    final_val_loss = log_loss(val_logits, y_val)
    val_losses = [h["val_loss"] for h in history]
    min_val_loss = min(val_losses)

    # Save artifacts
    ARTIFACTS_DIR.mkdir(parents=True, exist_ok=True)
    np.savez(ARTIFACTS_DIR / "model.npz", W=W, b=b, feature_dim=FEATURE_DIM, num_labels=NUM_LABELS, seed=SEED)
    print(f"Model saved to {ARTIFACTS_DIR / 'model.npz'}")

    # History for audit
    REPORTS_DIR.mkdir(parents=True, exist_ok=True)
    history_payload = {
        "schema_version": "1.0",
        "metric": "val_loss",
        "epochs": history,
        "history": history,
        "val_loss": [h["val_loss"] for h in history],
        "train_loss": [h["train_loss"] for h in history],
        "final_val_loss": final_val_loss,
        "min_val_loss": min_val_loss,
        "no_nan_or_inf": not any(np.isnan(h["val_loss"]) or np.isinf(h["val_loss"]) for h in history),
        "seed": SEED,
        "config": {
            "epochs": EPOCHS,
            "lr": LR,
            "lr_decay": LR_DECAY,
            "l2": L2,
            "feature_dim": FEATURE_DIM,
            "num_labels": NUM_LABELS,
        },
    }
    write_json(REPORTS_DIR / "history.json", round_floats_in_dict(history_payload))
    print(f"History saved to {REPORTS_DIR / 'history.json'}")

    return history_payload


if __name__ == "__main__":
    train()
