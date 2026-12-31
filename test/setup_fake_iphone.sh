#!/usr/bin/env bash
# Tạo các đường dẫn giống iPhone trên máy test (cần quyền root/sudo). Chỉ chạy trên máy CI hoặc máy ảo!
set -e
SUDO=""; [ "$(id -u)" != 0 ] && SUDO=sudo
$SUDO mkdir -p /System/Library/CoreServices /var/mobile/Documents
$SUDO tee /System/Library/CoreServices/SystemVersion.plist >/dev/null <<'PL'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>ProductName</key>
	<string>iPhone OS</string>
	<key>ProductVersion</key>
	<string>16.6</string>
</dict>
</plist>
PL
$SUDO tee /usr/local/bin/appinst >/dev/null <<'SH'
#!/usr/bin/env bash
# appinst giả: hợp lệ khi IPA là zip có Payload/*.app/Info.plist
f="$1"
if [ ! -f "$f" ]; then echo "appinst: file not found: $f" >&2; exit 1; fi
if unzip -l "$f" 2>/dev/null | grep -qE 'Payload/[^/]+\.app/Info\.plist'; then
  echo "appinst: Installing $f"; echo "appinst: Successfully installed"; exit 0
fi
echo "appinst: Failed to install: not a valid IPA" >&2; exit 1
SH
$SUDO chmod 755 /usr/local/bin/appinst
$SUDO chmod 777 /var/mobile/Documents
echo "Đã dựng iPhone giả."
