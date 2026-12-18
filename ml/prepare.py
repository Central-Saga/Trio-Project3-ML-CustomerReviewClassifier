#!/usr/bin/env python3
"""Buat data split train/val/test dari template representatif.

- Setiap baris: id, label, label_name, sha256, group, template
- Group = keluarga template (stress test no-leakage antar split)
- Label 0=NEGATIF, 1=POSITIF sesuai kontrak
- Teks Indonesia natural, tidak PII
"""

from __future__ import annotations

import csv
import hashlib
from pathlib import Path

from ml.common import (
    LABELS,
    SPLITS_DIR,
    ensure_dirs,
    sha256_text,
    write_split,
    set_seed,
)


PRODUCTS = [
    "aplikasi ini",
    "layanan kurir",
    "produk elektronik",
    "pakaian",
    "makanan",
    "minuman",
    "peralatan rumah",
    "perlengkapan olahraga",
    "buku",
    "mainan anak",
]

ASPECTS_POS = [
    "sangat bagus",
    "luar biasa",
    "memuaskan",
    "cepat dan aman",
    "harga terjangkau",
    "kualitas premium",
    "mudah digunakan",
    "tampilan menarik",
    "pengiriman tepat waktu",
    "pelayanan ramah",
]

ASPECTS_NEG = [
    "sangat mengecewakan",
    "rusak saat sampai",
    "tidak sesuai foto",
    "pelayanan lambat",
    "harga mahal tidak sepadan",
    "kualitas buruk",
    "susah digunakan",
    "pengiriman terlambat",
    "tidak ada respon CS",
    "bahan terasa murahan",
]

TEMPLATES_POS = [
    "Saya {sentiment} dengan {product}. {aspect}.",
    "{product} {aspect}, saya {sentiment}.",
    "Pengalaman {sentiment} beli {product}. {aspect}.",
    "Rekomendasi {product} karena {aspect}.",
    "{product} ini {aspect}, pasti beli lagi.",
    "Terima kasih {product} {aspect}.",
    "Setelah pakai {product} saya merasa {sentiment}. {aspect}.",
    "Order {product} kedua kali karena {aspect}.",
    "Puas banget, {product} {aspect}.",
    "Nilai {product} exceeded ekspektasi, {aspect}.",
    "Baru pakai {product}, sekarang {aspect}.",
    "Banyak review positif untuk {product} dan memang {aspect}.",
    "Penjual {product} profesional, {aspect}.",
    "Pengiriman {product} cepat, {aspect}.",
    "Saya {sentiment}, {product} {aspect}.",
]

TEMPLATES_NEG = [
    "Saya {sentiment} dengan {product}. {aspect}.",
    "{product} {aspect}, saya {sentiment}.",
    "Pengalaman {sentiment} beli {product}. {aspect}.",
    "Jangan beli {product} karena {aspect}.",
    "{product} ini {aspect}, menyesal beli.",
    "Keluhan {product} {aspect}, tidak dijawab.",
    "Setelah pakai {product} saya merasa {sentiment}. {aspect}.",
    "Order {product} kedua kali tapi {aspect}.",
    "Sangat kecewa, {product} {aspect}.",
    "Nilai {product} jauh di bawah ekspektasi, {aspect}.",
    "Baru pakai {product}, ternyata {aspect}.",
    "Banyak review negatif untuk {product} dan memang {aspect}.",
    "Penjual {product} tidak responsif, {aspect}.",
    "Pengiriman {product} telat, {aspect}.",
    "Saya {sentiment}, {product} {aspect}.",
]


def expand_templates(
    templates: list[str],
    products: list[str],
    sentiments: list[str],
    aspects: list[str],
    group_prefix: str,
    label: int,
    rng,
) -> list[dict]:
    rows: list[dict] = []
    group_counter = 0
    for tpl in templates:
        group_id = f"{group_prefix}{group_counter:04d}"
        group_counter += 1
        for _ in range(40):  # 40 variasi per template keluarga
            product = rng.choice(products)
            sentiment = rng.choice(sentiments)
            aspect = rng.choice(aspects)
            text = tpl.format(product=product, sentiment=sentiment, aspect=aspect)
            rows.append(
                {
                    "id": "",  # diisi nanti
                    "label": str(label),
                    "label_name": LABELS[label],
                    "sha256": sha256_text(text),
                    "group": group_id,
                    "template": text,
                }
            )
    return rows


def main() -> None:
    ensure_dirs()
    rng = set_seed()
    print("Generating splits...")

    # 120 grup: 60 positif + 60 negatif
    pos_rows = expand_templates(
        TEMPLATES_POS,
        PRODUCTS,
        ["puas", "senang", "senang banget", "recommended", "mantap"],
        ASPECTS_POS,
        "pos_",
        1,
        rng,
    )
    neg_rows = expand_templates(
        TEMPLATES_NEG,
        PRODUCTS,
        ["kecewa", "tidak puas", "menyesal", "tidak recommended", "gagal"],
        ASPECTS_NEG,
        "neg_",
        0,
        rng,
    )

    all_rows = pos_rows + neg_rows
    rng.shuffle(all_rows)

    # Assign integer IDs
    for idx, row in enumerate(all_rows, 1):
        row["id"] = str(idx)

    # Split by group (no group overlap)
    groups = sorted({row["group"] for row in all_rows})
    rng.shuffle(groups)
    n_train = int(len(groups) * 0.8)
    n_val = int(len(groups) * 0.1)
    train_groups = set(groups[:n_train])
    val_groups = set(groups[n_train : n_train + n_val])
    test_groups = set(groups[n_train + n_val :])

    train_rows = [r for r in all_rows if r["group"] in train_groups]
    val_rows = [r for r in all_rows if r["group"] in val_groups]
    test_rows = [r for r in all_rows if r["group"] in test_groups]

    print(
        f"Groups: train={len(train_groups)} val={len(val_groups)} test={len(test_groups)}"
    )
    print(f"Rows:   train={len(train_rows)} val={len(val_rows)} test={len(test_rows)}")

    # Verifikasi no overlap
    assert train_groups.isdisjoint(val_groups)
    assert train_groups.isdisjoint(test_groups)
    assert val_groups.isdisjoint(test_groups)

    write_split("train", train_rows)
    write_split("val", val_rows)
    write_split("test", test_rows)

    print("Done. Files written to:", SPLITS_DIR)


if __name__ == "__main__":
    main()
