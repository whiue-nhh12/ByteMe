#!/usr/bin/env python3
"""Write the synthetic login fixture expected by checkout.js."""
import json
import os
import sys
from pathlib import Path


output = Path(sys.argv[1] if len(sys.argv) > 1 else "/kaggle/working/checkout-customers.json")
password = os.environ.get("CHECKOUT_PASSWORD", "ByteMeDemo!2026")
users = [
    {
        "email": f"bench_checkout_{number:02d}@byteme.example",
        "password": password,
    }
    for number in range(1, 51)
]
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(users, indent=2), encoding="utf-8")
print(f"Wrote {len(users)} synthetic benchmark logins to {output}")
