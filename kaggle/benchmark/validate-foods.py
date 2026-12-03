#!/usr/bin/env python3
"""Check menu API filtering/order against the same MySQL snapshot."""

from __future__ import annotations

import argparse
import json
import os
import subprocess
from pathlib import Path

import requests


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default=os.getenv("BASE_URL", "http://127.0.0.1:8080"))
    parser.add_argument("--category-id", type=int, default=int(os.getenv("CATEGORY_ID", "1")))
    parser.add_argument("--food-id", type=int, default=int(os.getenv("FOOD_ID", "1")))
    parser.add_argument("--db-name", default=os.getenv("DB_NAME", "starter"))
    parser.add_argument("--db-user", default=os.getenv("DB_USERNAME", "starter"))
    parser.add_argument("--db-host", default=os.getenv("DB_HOST", "127.0.0.1"))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    if args.category_id < 1 or args.food_id < 1:
        parser.error("category and food IDs must be positive")
    query = (
        "SELECT id, category_id, status FROM foods "
        f"WHERE category_id = {args.category_id} ORDER BY id"
    )
    env = os.environ.copy()
    mysql_rows = subprocess.check_output(
        ["mysql", "--batch", "--skip-column-names", "--protocol=TCP", "-h", args.db_host,
         "-u", args.db_user, args.db_name, "-e", query],
        env=env, text=True,
    )
    records = [tuple(line.split("\t")) for line in mysql_rows.splitlines() if line.strip()]
    expected_active = [int(row[0]) for row in records if row[2] == "ACTIVE"]
    inactive_ids = [int(row[0]) for row in records if row[2] != "ACTIVE"]
    if not expected_active or not inactive_ids:
        raise RuntimeError("Fixture needs ACTIVE and INACTIVE foods in the selected category")

    response = requests.get(
        f"{args.base_url.rstrip('/')}/api/foods",
        params={"categoryId": args.category_id}, timeout=30,
    )
    response.raise_for_status()
    actual = response.json()
    if not isinstance(actual, list):
        raise AssertionError("GET /api/foods must return a JSON list")
    actual_ids = [int(item["id"]) for item in actual]
    if actual_ids != expected_active:
        raise AssertionError("API list IDs differ from ordered ACTIVE IDs in MySQL")
    if any(int(item["categoryId"]) != args.category_id for item in actual):
        raise AssertionError("API returned a food outside the requested category")
    if any(item.get("status") != "ACTIVE" for item in actual):
        raise AssertionError("API returned a food whose status is not ACTIVE")

    detail = requests.get(f"{args.base_url.rstrip('/')}/api/foods/{args.food_id}", timeout=30)
    if detail.status_code != 200 or detail.json().get("status") != "ACTIVE":
        raise AssertionError("Configured detail food must be ACTIVE and return HTTP 200")
    inactive_id = inactive_ids[0]
    inactive_detail = requests.get(f"{args.base_url.rstrip('/')}/api/foods/{inactive_id}", timeout=30)
    if inactive_detail.status_code != 404:
        raise AssertionError(f"Inactive detail food {inactive_id} should return HTTP 404")

    result = {
        "category_id": args.category_id,
        "expected_active_ids": expected_active,
        "actual_ids": actual_ids,
        "inactive_ids_excluded": inactive_ids,
        "detail_food_id": args.food_id,
        "inactive_detail_probe_id": inactive_id,
        "list_http_status": response.status_code,
        "active_detail_http_status": detail.status_code,
        "inactive_detail_http_status": inactive_detail.status_code,
        "ordering_and_filtering": "PASS",
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
