#!/usr/bin/env python3
"""iPhone giả để test VTA iOS Installer khi không có iPhone thật.

Là một SSH/SFTP server (asyncssh) chạy lệnh bằng bash thật trên máy test.
Script setup_fake_iphone.sh tạo sẵn các đường dẫn giống iPhone:
  /System/Library/CoreServices/SystemVersion.plist  (iOS 16.6)
  /var/mobile/Documents
  /usr/local/bin/appinst  (giả: kiểm tra IPA rồi báo thành công / thất bại)
Mọi lệnh nhận được ghi vào fake_iphone.log để đối chiếu.
"""
import asyncio, os, sys, asyncssh

PORT = int(os.environ.get("FAKE_PORT", "2222"))
USER, PASSWORD = "root", "alpine"
LOG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fake_iphone.log")


def log(msg):
    with open(LOG, "a") as f:
        f.write(msg + "\n")


class Server(asyncssh.SSHServer):
    def begin_auth(self, username):
        return True

    def password_auth_supported(self):
        return True

    def validate_password(self, username, password):
        ok = username == USER and password == PASSWORD
        log(f"AUTH {username} {'OK' if ok else 'FAIL'}")
        return ok


async def handle(process: asyncssh.SSHServerProcess):
    cmd = process.command or ""
    log(f"EXEC {cmd}")
    data = await process.stdin.read()          # đọc tới khi client đóng stdin
    p = await asyncio.create_subprocess_exec(
        "bash", "-c", cmd,
        stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
    out, err = await p.communicate(data.encode() if isinstance(data, str) else data)
    process.stdout.write(out.decode(errors="replace"))
    process.stderr.write(err.decode(errors="replace"))
    log(f"EXIT {p.returncode}")
    process.exit(p.returncode)


async def main():
    key = asyncssh.generate_private_key("ssh-rsa", key_size=2048)
    await asyncssh.create_server(
        Server, "0.0.0.0", PORT, server_host_keys=[key],
        process_factory=handle, sftp_factory=True, encoding="utf-8")
    print(f"iPhone giả đang chạy ở cổng {PORT} (root/alpine)", flush=True)
    await asyncio.Future()

if __name__ == "__main__":
    asyncio.run(main())
