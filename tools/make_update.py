#!/usr/bin/env python3
"""生成更新清单 update.json。

用法示例：
  make_update.py --apk dist/Play5-ADB-v1.2.0.apk --package local.play5.adb \
    --version-code 3 --version-name 1.2.0 --out-dir server \
    [--patch patch-2-3.p5patch --patch-base-version 2 --patch-base-sha <sha256>] \
    [--changelog "修复..."] [--published-at ISO8601]
"""

import argparse
import datetime
import hashlib
import json
import os
import sys


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(1024 * 1024)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def safe_name(name):
    if not name or name in (".", "..") or "/" in name or "\\" in name or ".." in name:
        raise SystemExit("非法文件名：%r" % name)
    return name


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apk", required=True)
    ap.add_argument("--package", required=True)
    ap.add_argument("--version-code", type=int, required=True)
    ap.add_argument("--version-name", required=True)
    ap.add_argument("--out-dir", required=True)
    ap.add_argument("--changelog", default="")
    ap.add_argument("--published-at", default="")
    ap.add_argument("--patch", default="")
    ap.add_argument("--patch-base-version", type=int, default=0)
    ap.add_argument("--patch-base-sha", default="")
    ap.add_argument("--patch-base-apk", default="")
    args = ap.parse_args()

    apk = args.apk
    if not os.path.isfile(apk):
        raise SystemExit("APK 不存在：%s" % apk)
    name = safe_name(os.path.basename(apk))

    data = {
        "schema": 1,
        "package": args.package,
        "versionCode": args.version_code,
        "versionName": args.version_name,
        "apk": name,
        "apkSha256": sha256_file(apk),
        "apkSize": os.path.getsize(apk),
        "changelog": args.changelog,
        "publishedAt": args.published_at or datetime.datetime.now().astimezone().isoformat(timespec="seconds"),
    }

    if args.patch:
        if not os.path.isfile(args.patch):
            raise SystemExit("补丁不存在：%s" % args.patch)
        base_sha = args.patch_base_sha
        if not base_sha and args.patch_base_apk:
            base_sha = sha256_file(args.patch_base_apk)
        if not base_sha:
            raise SystemExit("补丁缺少基包 SHA-256（--patch-base-sha 或 --patch-base-apk）")
        data["patch"] = {
            "baseVersionCode": args.patch_base_version,
            "baseSha256": base_sha,
            "file": safe_name(os.path.basename(args.patch)),
            "sha256": sha256_file(args.patch),
            "size": os.path.getsize(args.patch),
        }

    os.makedirs(args.out_dir, exist_ok=True)
    out = os.path.join(args.out_dir, "update.json")
    with open(out, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("已生成：%s" % out)


if __name__ == "__main__":
    try:
        main()
    except SystemExit:
        raise
    except Exception as e:
        print("make_update 失败：%s" % e, file=sys.stderr)
        sys.exit(1)
