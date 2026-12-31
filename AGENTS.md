# VTA iOS Installer — luật dự án

App Android (Kotlin, giao diện View thuần, không Compose) cài file IPA sang iPhone **đã jailbreak** qua Wi‑Fi (SSH + SFTP).
Chủ dự án: Võ Thái Anh – VTA Studio. Logo husky. Giao diện tiếng Việt.

## Cấu trúc
- `app/src/main/java/.../core/` — lõi thuần Kotlin, KHÔNG dùng API Android (để test được trên JVM):
  `IpaInfo.kt` (đọc IPA, Mach-O), `Ssh.kt` (JSch), `Installer.kt` (dò iPhone, lệnh cài), `Scanner.kt` (quét LAN).
- `MainActivity.kt` — toàn bộ giao diện, 4 tab. `Store.kt` — lưu iPhone (mật khẩu mã hoá) + lịch sử.
- `test/` — iPhone giả (asyncssh) + IPA mẫu, dùng trong GitHub Actions.

## Luật
1. Mỗi bản phát hành: tăng `versionCode` và `versionName` trong `app/build.gradle.kts`. Bản này hiện trong tab Giới thiệu.
2. Sửa lỗi hay làm chỗ khác thường → ghi comment "Vì sao: …" ngay cạnh.
3. Mọi lỗi hiện cho người dùng phải là tiếng Việt dễ hiểu (`FriendlyException`).
4. Không đưa mật khẩu vào chuỗi lệnh SSH (sudo đọc từ stdin).
5. Build trên GitHub Actions (`.github/workflows/build.yml`): chạy test với iPhone giả rồi đăng APK lên Releases.
   Build lỗi → nhật ký nằm ở nhánh `build-log` (errors.txt, tail.txt, test-results.txt).
6. Không dùng IPA của người khác để test — chỉ IPA mẫu tự tạo (`test/make_demo_ipa.py`).

## Lộ trình
0.1 jailbreak (appinst / TrollStore) → 0.2 nhập file ghép đôi + ký Apple ID → 0.3 ghép đôi qua cáp USB‑C từ Android → 0.4 tự gia hạn 7 ngày.
