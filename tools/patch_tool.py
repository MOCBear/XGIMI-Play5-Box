#!/usr/bin/env python3
"""P5ADB 增量补丁工具。

补丁格式（.p5patch 为 zip）：
  meta.json  {"format":1,"baseSha256":...,"targetSha256":...,"targetSize":...,
              "ops":[["copy",offset,length],["add",length],...],"dataSize":...}
  data.bin   所有 add 操作的数据按顺序拼接

算法：新 APK 按 1KB 分块（最后一块可不足），在旧 APK 中按任意偏移查找相同字节块；
命中则复制旧文件区间，否则追加新数据；相邻同类操作合并。

用法：
  patch_tool.py make OLD NEW PATCH
  patch_tool.py apply PATCH OLD OUT
  patch_tool.py --self-test
"""

import hashlib
import json
import os
import random
import sys
import tempfile
import zipfile

BLOCK = 1024
FORMAT = 1


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            chunk = f.read(1024 * 1024)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def make_patch(old_path, new_path, patch_path):
    with open(old_path, "rb") as f:
        old_data = f.read()
    with open(new_path, "rb") as f:
        new_data = f.read()

    # 旧文件在任意偏移查找新块：bytes.find 在 C 层扫描，适合百 KB 级 APK；
    # 相比按固定偏移建索引，能容忍 APK 因前部条目变长导致的整体位移。
    ops = []
    data = bytearray()

    def add_copy(off, length):
        if length <= 0:
            return
        if ops and ops[-1][0] == "copy" and ops[-1][1] + ops[-1][2] == off:
            ops[-1][2] += length
        else:
            ops.append(["copy", off, length])

    def add_literal(chunk):
        if not chunk:
            return
        if ops and ops[-1][0] == "add":
            ops[-1][1] += len(chunk)
        else:
            ops.append(["add", len(chunk)])
        data.extend(chunk)

    for off in range(0, len(new_data), BLOCK):
        chunk = new_data[off:off + BLOCK]
        pos = old_data.find(chunk)
        if pos >= 0:
            add_copy(pos, len(chunk))
        else:
            add_literal(chunk)

    meta = {
        "format": FORMAT,
        "baseSha256": sha256_bytes(old_data),
        "targetSha256": sha256_bytes(new_data),
        "targetSize": len(new_data),
        "ops": ops,
        "dataSize": len(data),
        "blockSize": BLOCK,
    }
    os.makedirs(os.path.dirname(os.path.abspath(patch_path)) or ".", exist_ok=True)
    with zipfile.ZipFile(patch_path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.writestr("meta.json", json.dumps(meta, separators=(",", ":")))
        z.writestr("data.bin", bytes(data))
    return meta


def apply_patch(patch_path, old_path, out_path):
    with zipfile.ZipFile(patch_path, "r") as z:
        meta = json.loads(z.read("meta.json").decode("utf-8"))
        if meta.get("format") != FORMAT:
            raise ValueError("不支持的补丁格式")
        data = z.read("data.bin")

    if "baseSha256" in meta and sha256_file(old_path) != meta["baseSha256"]:
        raise ValueError("补丁基包 SHA-256 不符")

    di = 0
    total = 0
    out_dir = os.path.dirname(os.path.abspath(out_path))
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    with open(old_path, "rb") as base, open(out_path, "wb") as out:
        for op in meta["ops"]:
            if op[0] == "copy":
                _, off, length = op
                if off < 0 or length < 0:
                    raise ValueError("copy 参数非法")
                base.seek(off)
                buf = base.read(length)
                if len(buf) != length:
                    raise ValueError("copy 越界")
                out.write(buf)
                total += length
            elif op[0] == "add":
                length = op[1]
                buf = data[di:di + length]
                if len(buf) != length:
                    raise ValueError("补丁数据不足")
                out.write(buf)
                di += length
                total += length
            else:
                raise ValueError("未知操作：%r" % (op,))
    if di != len(data):
        raise ValueError("补丁数据有多余字节")
    if total != meta["targetSize"]:
        raise ValueError("输出大小不符：%d != %d" % (total, meta["targetSize"]))
    if sha256_file(out_path) != meta["targetSha256"]:
        raise ValueError("输出 SHA-256 不符")


def self_test():
    rng = random.Random(20261217)
    with tempfile.TemporaryDirectory() as d:
        old = os.path.join(d, "old.apk")
        new = os.path.join(d, "new.apk")
        patch = os.path.join(d, "p.p5patch")
        out = os.path.join(d, "out.apk")
        # 构造有共有块也有变化块的数据，大小不是 4KB 的整数倍
        shared = bytes(rng.randrange(256) for _ in range(4096 * 8))
        old_data = shared + bytes(rng.randrange(256) for _ in range(3000))
        new_data = shared[:4096 * 3] + bytes(rng.randrange(256) for _ in range(5000)) \
            + shared[4096 * 3:]
        with open(old, "wb") as f:
            f.write(old_data)
        with open(new, "wb") as f:
            f.write(new_data)
        meta = make_patch(old, new, patch)
        apply_patch(patch, old, out)
        with open(out, "rb") as f:
            got = f.read()
        assert got == new_data, "补丁往返失败"
        assert meta["ops"], "补丁为空"
        # 基包不符时必须失败
        other = os.path.join(d, "other.bin")
        with open(other, "wb") as f:
            f.write(b"not the same base")
        try:
            apply_patch(patch, other, out)
            raise AssertionError("基包不符时未报错")
        except ValueError:
            pass
    print("self-test OK")


def usage():
    print("用法：patch_tool.py make OLD NEW PATCH | apply PATCH OLD OUT | --self-test")
    sys.exit(2)


def main(argv):
    if len(argv) < 2:
        usage()
    cmd = argv[1]
    if cmd == "--self-test":
        self_test()
    elif cmd == "make" and len(argv) == 5:
        meta = make_patch(argv[2], argv[3], argv[4])
        print("补丁已生成：%s（%d 字节，%d 个操作，新增数据 %d 字节）"
              % (argv[4], os.path.getsize(argv[4]), len(meta["ops"]), meta["dataSize"]))
    elif cmd == "apply" and len(argv) == 5:
        apply_patch(argv[2], argv[3], argv[4])
        print("补丁应用完成：%s" % argv[4])
    else:
        usage()


if __name__ == "__main__":
    main(sys.argv)
