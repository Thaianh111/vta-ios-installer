#!/usr/bin/env python3
"""Tạo IPA mẫu nhỏ (tự làm, không phải app của ai) để test."""
import struct, sys, zipfile
out = sys.argv[1] if len(sys.argv) > 1 else "VTA-Demo.ipa"
plist = b'''<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>com.vtastudio.demo</string>
<key>CFBundleDisplayName</key><string>VTA Demo</string>
<key>CFBundleShortVersionString</key><string>1.0</string>
<key>CFBundleExecutable</key><string>Demo</string>
<key>MinimumOSVersion</key><string>14.0</string>
</dict></plist>'''
# Mach-O 64-bit nhỏ có LC_ENCRYPTION_INFO_64 với cryptid = 0 (không mã hoá)
lc = struct.pack("<IIIIII", 0x2C, 24, 0x4000, 0, 0, 0)
hdr = struct.pack("<IiiIIIII", 0xFEEDFACF, 0x0100000C, 0, 2, 1, len(lc), 0, 0)
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("Payload/Demo.app/Info.plist", plist)
    z.writestr("Payload/Demo.app/Demo", hdr + lc + b"\0" * 64)
print("Đã tạo", out)
