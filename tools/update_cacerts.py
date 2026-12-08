#!/usr/bin/env python3
"""Regenerate app/src/main/res/raw/cacerts.bin from Mozilla's CA list.

Source: https://curl.se/ca/cacert.pem (Mozilla NSS trusted roots, extracted by curl).
Output format: repeated [4-byte big-endian length][DER certificate].

Usage: python3 tools/update_cacerts.py path/to/cacert.pem
"""
import base64, re, struct, sys, os

src = sys.argv[1]
pem = open(src, encoding="ascii", errors="replace").read()
blocks = re.findall(r"-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", pem, re.S)
out_path = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw", "cacerts.bin")
with open(out_path, "wb") as f:
    for b in blocks:
        der = base64.b64decode("".join(b.split()))
        f.write(struct.pack(">I", len(der)))
        f.write(der)
print("wrote %d certificates to %s" % (len(blocks), os.path.normpath(out_path)))
