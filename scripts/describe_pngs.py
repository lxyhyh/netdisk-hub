#!/usr/bin/env python3
"""打印目录下所有 PNG 的像素尺寸。

只用于 CI 日志：截图是否真的产生、分辨率是否正常，靠日志就能看出来，
不必先把 artifacts 下载到本地才知道。读不出来时返回非 0，但不能让构建失败，
所以调用处用的是 `|| true`。
"""

import glob
import os
import struct
import sys


def png_size(path):
    with open(path, "rb") as handle:
        head = handle.read(24)
    if len(head) < 24 or head[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    return struct.unpack(">II", head[16:24])


def main(argv):
    directory = argv[1] if len(argv) > 1 else "app/build/ui-screenshots"
    paths = sorted(glob.glob(os.path.join(directory, "*.png")))
    if not paths:
        print("no png under " + directory)
        return 1
    for path in paths:
        size = png_size(path)
        if size is None:
            print("%s <not a png>" % os.path.basename(path))
            continue
        print("%s %dx%d %d bytes" % (os.path.basename(path), size[0], size[1], os.path.getsize(path)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))