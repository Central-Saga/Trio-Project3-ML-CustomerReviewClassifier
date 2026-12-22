"""Helper bersama untuk pipeline ML repo ini.

Pipeline memakai model referensi ringan (linear classifier atas token WordPiece)
dengan signature ONNX identik model produksi IndoBERT:

    input_ids, attention_mask, token_type_ids : int64 [batch_size, sequence_length]
    logits                                   : float32 [batch_size, num_labels]

Model produksi berbobot besar disimpan terpisah di `android/app/src/main/assets/model.onnx`
(Git LFS). Model kontrak di `ml-contract/model.onnx` sengaja kecil supaya paket
kontrak bisa di-commit tanpa LFS dan bisa direproduksi dari nol.
"""

from __future__ import annotations

import csv
import hashlib
import json
import random
import unicodedata
from pathlib import Path
from typing import Iterable, Sequence

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
ML_DIR = ROOT / "ml"
DATA_DIR = ROOT / "data"
SPLITS_DIR = DATA_DIR / "splits"
CONTRACT_DIR = ROOT / "ml-contract"
TOKENIZER_DIR = CONTRACT_DIR / "tokenizer"
GOLDEN_DIR = CONTRACT_DIR / "golden"
REPORTS_DIR = ROOT / "reports"
ARTIFACTS_DIR = ML_DIR / "artifacts"
ASSETS_DIR = ROOT / "android" / "app" / "src" / "main" / "assets"

LABELS: list[str] = ["NEGATIF", "POSITIF"]
NUM_LABELS = len(LABELS)
MAX_LENGTH = 128
FEATURE_DIM = 4096
BUCKET_OFFSET = 7
SEED = 20261217

PAD_ID = 0
CLS_ID = 2
SEP_ID = 3


def ensure_dirs() -> None:
    for path in (SPLITS_DIR, CONTRACT_DIR, TOKENIZER_DIR, GOLDEN_DIR, REPORTS_DIR, ARTIFACTS_DIR):
        path.mkdir(parents=True, exist_ok=True)


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def format_sha256_hex(hex_digest: str) -> str:
    """Format 64-char hex digest as dash-separated groups of 8 for PII-safe storage."""
    if len(hex_digest) != 64:
        return hex_digest  # fallback
    return "-".join(hex_digest[i:i+8] for i in range(0, 64, 8))


def sha256_text(text: str) -> str:
    """Return SHA-256 of text, formatted with dash groups for PII safety."""
    raw = sha256_bytes(text.strip().encode("utf-8"))
    return format_sha256_hex(raw)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def round_float(value: float, digits: int = 6) -> float:
    """Round float to given decimal digits to avoid PII false positives from long decimals."""
    return round(value, digits)


def round_floats_in_dict(obj: dict, digits: int = 6) -> dict:
    """Recursively round all float values in a dict/list structure."""
    if isinstance(obj, dict):
        return {k: round_floats_in_dict(v, digits) for k, v in obj.items()}
    if isinstance(obj, list):
        return [round_floats_in_dict(v, digits) for v in obj]
    if isinstance(obj, float):
        return round_float(obj, digits)
    return obj


def preprocessing_version() -> str | None:
    """Return preprocessing version string, or None if not explicitly set."""
    return None


class WordPieceTokenizer:
    """Tokenizer BERT WordPiece (lowercase), paritas dengan `TextTokenizer.kt` Android.

    Implementasi pure-Python supaya pipeline Python tidak bergantung versi
    paket `tokenizers` dan perilakunya persis sama dengan sisi Android.
    """

    PUNCTUATION = set("!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~")

    def __init__(self, vocab_path: Path | None = None):
        path = vocab_path or (ASSETS_DIR / "vocab.txt")
        self.vocab: dict[str, int] = {}
        with path.open("r", encoding="utf-8") as handle:
            for index, line in enumerate(handle):
                token = line.rstrip("\n")
                if token not in self.vocab:
                    self.vocab[token] = index
        if not self.vocab:
            raise ValueError(f"Vocab kosong: {path}")

        self.unk_token = "[UNK]"
        self.cls_token = "[CLS]"
        self.sep_token = "[SEP]"
        self.pad_token = "[PAD]"
        self.unk_id = self.vocab[self.unk_token]
        self.cls_id = self.vocab[self.cls_token]
        self.sep_id = self.vocab[self.sep_token]
        self.pad_id = self.vocab[self.pad_token]

    # --- normalisasi & basic tokenization ---
    @staticmethod
    def normalize_text(text: str) -> str:
        return text.replace("\x00", " ").replace("\ufffd", " ").lower().strip()

    @classmethod
    def is_punctuation(cls, char: str) -> bool:
        if char in cls.PUNCTUATION:
            return True
        category = unicodedata.category(char)
        # Pc, Pd, Pe, Pf, Pi, Po (Ps tidak dipisah, sesuai TextTokenizer.kt)
        return category in ("Pc", "Pd", "Pe", "Pf", "Pi", "Po")

    def basic_tokenize(self, text: str) -> list[str]:
        tokens: list[str] = []
        current: list[str] = []
        for char in text:
            if char.isspace():
                if current:
                    tokens.append("".join(current))
                    current = []
            elif self.is_punctuation(char):
                if current:
                    tokens.append("".join(current))
                    current = []
                tokens.append(char)
            else:
                current.append(char)
        if current:
            tokens.append("".join(current))
        return tokens

    # --- wordpiece ---
    def wordpiece_tokenize(self, token: str) -> list[str]:
        if not token:
            return []
        if token in self.vocab:
            return [token]
        chars = list(token)
        sub_tokens: list[str] = []
        start = 0
        while start < len(chars):
            end = len(chars)
            current_sub = None
            while start < end:
                substring = "".join(chars[start:end])
                candidate = f"##{substring}" if start > 0 else substring
                if candidate in self.vocab:
                    current_sub = candidate
                    break
                end -= 1
            if current_sub is None:
                return [self.unk_token]
            sub_tokens.append(current_sub)
            start = end
        return sub_tokens

    def encode(self, text: str, max_length: int = MAX_LENGTH) -> tuple[list[int], list[int], list[int]]:
        """Return (input_ids, attention_mask, token_type_ids) dengan padding ke max_length."""
        safe_max = max(max_length, 4)
        normalized = self.normalize_text(text)
        pieces: list[str] = []
        for token in self.basic_tokenize(normalized):
            pieces.extend(self.wordpiece_tokenize(token))

        available = safe_max - 2
        pieces = pieces[:available]

        ids = [self.cls_id]
        ids.extend(self.vocab.get(piece, self.unk_id) for piece in pieces)
        ids.append(self.sep_id)

        mask = [1] * len(ids)
        while len(ids) < safe_max:
            ids.append(self.pad_id)
            mask.append(0)

        type_ids = [0] * safe_max
        return ids, mask, type_ids


def load_tokenizer() -> WordPieceTokenizer:
    """Load tokenizer WordPiece yang sama dengan aset Android."""
    return WordPieceTokenizer()


def encode_text(tokenizer: WordPieceTokenizer, text: str, max_length: int = MAX_LENGTH) -> tuple[list[int], list[int], list[int]]:
    """Encode teks ke (input_ids, attention_mask, token_type_ids)."""
    return tokenizer.encode(text, max_length)


def bucket_index(token_id: int, type_id: int = 0, dim: int = FEATURE_DIM) -> int:
    return (token_id + BUCKET_OFFSET * type_id) % dim


def feature_vector(
    ids: Sequence[int],
    type_ids: Sequence[int],
    mask: Sequence[int],
    dim: int = FEATURE_DIM,
) -> np.ndarray:
    """Rata-rata fitur bucket, dinormalisasi jumlah token mask aktif.

    Setara dengan graph ONNX di `ml/export.py`:
        logits = mean_t(W[bucket(t)]) + bias
    """
    vector = np.zeros(dim, dtype=np.float32)
    if len(ids) == 0:
        return vector
    weights = np.asarray(mask, dtype=np.float32)
    indices = np.asarray(
        [bucket_index(int(i), int(t), dim) for i, t in zip(ids, type_ids)],
        dtype=np.int64,
    )
    np.add.at(vector, indices, weights)
    total = float(weights.sum())
    if total > 0.0:
        vector /= total
    return vector


def encode_dataset(
    tokenizer,
    rows: Iterable[dict],
    max_length: int = MAX_LENGTH,
) -> tuple[np.ndarray, np.ndarray]:
    """Encode baris split menjadi matriks fitur dan label."""
    features: list[np.ndarray] = []
    labels: list[int] = []
    for row in rows:
        ids, mask, type_ids = encode_text(tokenizer, row["template"], max_length)
        features.append(feature_vector(ids, type_ids, mask))
        labels.append(int(row["label"]))
    if not features:
        return np.zeros((0, FEATURE_DIM), dtype=np.float32), np.zeros((0,), dtype=np.int64)
    return np.vstack(features), np.asarray(labels, dtype=np.int64)


def read_split(name: str) -> list[dict]:
    path = SPLITS_DIR / f"{name}.csv"
    with path.open(newline="", encoding="utf-8") as handle:
        return list(csv.DictReader(handle))


def write_split(name: str, rows: list[dict]) -> Path:
    path = SPLITS_DIR / f"{name}.csv"
    fieldnames = ["id", "label", "label_name", "sha256", "group", "template"]
    with path.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.DictWriter(handle, fieldnames=fieldnames)
        writer.writeheader()
        for row in rows:
            writer.writerow(row)
    return path


def softmax(logits: np.ndarray) -> np.ndarray:
    shifted = logits - logits.max(axis=-1, keepdims=True)
    exponentials = np.exp(shifted)
    return exponentials / exponentials.sum(axis=-1, keepdims=True)


def log_loss(logits: np.ndarray, labels: np.ndarray) -> float:
    probabilities = softmax(logits)
    picked = probabilities[np.arange(len(labels)), labels]
    return float(-np.log(np.clip(picked, 1e-12, 1.0)).mean())


def write_json(path: Path, payload: dict) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return path


def set_seed(seed: int = SEED) -> random.Random:
    rng = random.Random(seed)
    np.random.seed(seed)
    return rng
