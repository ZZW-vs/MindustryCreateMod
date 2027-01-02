#!/usr/bin/env python3
"""把 assets/blander 下的 OBJ 模型转换为 assets/mmd/*.zmdl + png 贴图 (依赖 Pillow)。

格式 (整体 zlib 压缩, 大端): int 组数; 每组: UTF 贴图名("" = 纯色), 4 字节颜色, int 顶点数,
顶点 = x y z (float, 模型高度归一化为 1 且居中) nx ny nz (byte) u v (float)。
"""
import os, struct, zlib
from PIL import Image

SRC, OUT = "assets/blander", "assets/mmd"
MODELS = {
    "miku-white": "初音未来/初音未来_白.obj",
    "miku-black": "初音未来/初音未来_黑.obj",
    "teto": "重音teto/重音Teto normal.obj",
    "teto-yandere": "重音teto/重音Teto yandere.obj",
}
textures = {}

def texture(folder, name):
    stem = os.path.splitext(os.path.basename(name))[0]
    for cand in [name, "tex/" + name, "tex/" + os.path.basename(name), "tex/" + stem + ".tga",
                 "tex/" + stem + ".dds", "tex/" + stem + ".bmp", "tex/" + stem + ".png"]:
        path = os.path.join(folder, cand)
        if os.path.isfile(path):
            if path not in textures:
                img = Image.open(path).convert("RGBA")
                img.thumbnail((1024, 1024))
                # 部分 tga 的 alpha 通道是空的, 视为不透明
                if img.getchannel("A").getextrema()[1] < 8:
                    img.putalpha(255)
                key = f"t{len(textures)}.png"
                img.save(os.path.join(OUT, key), optimize=True)
                textures[path] = key
            return textures[path]
    print("  缺少贴图", name)
    return ""

def mtl(path):
    mats, cur = {}, None
    for line in open(path, encoding="utf-8", errors="ignore"):
        p = line.strip().split(maxsplit=1)
        if len(p) < 2: continue
        if p[0] == "newmtl": cur = mats[p[1]] = {"Kd": (0.8, 0.8, 0.8), "map": None}
        elif p[0] == "Kd": cur["Kd"] = tuple(map(float, p[1].split()))
        elif p[0] == "map_Kd": cur["map"] = p[1]
    return mats

for key, rel in MODELS.items():
    path = os.path.join(SRC, rel)
    folder = os.path.dirname(path)
    v, vt, vn, faces, mats, cur = [], [], [], {}, {}, ""
    for line in open(path, encoding="utf-8", errors="ignore"):
        p = line.split()
        if not p: continue
        if p[0] == "v": v.append(tuple(map(float, p[1:4])))
        elif p[0] == "vt": vt.append(tuple(map(float, p[1:3])))
        elif p[0] == "vn": vn.append(tuple(map(float, p[1:4])))
        elif p[0] == "mtllib": mats = mtl(os.path.join(folder, line.split(maxsplit=1)[1].strip()))
        elif p[0] == "usemtl": cur = line.split(maxsplit=1)[1].strip()
        elif p[0] == "f":
            ids = [[int(x) if x else 0 for x in (s.split("/") + ["", ""])[:3]] for s in p[1:]]
            for i in range(1, len(ids) - 1):
                faces.setdefault(cur, []).extend((ids[0], ids[i], ids[i + 1]))
    lo = [min(c[i] for c in v) for i in range(3)]
    hi = [max(c[i] for c in v) for i in range(3)]
    mid = [(a + b) / 2 for a, b in zip(lo, hi)]
    s = 1.0 / (hi[1] - lo[1])
    out = bytearray(struct.pack(">i", len(faces)))
    for name, verts in faces.items():
        m = mats.get(name, {"Kd": (0.8, 0.8, 0.8), "map": None})
        tex = texture(folder, m["map"]) if m["map"] else ""
        color = (255, 255, 255, 255) if tex else tuple(int(max(0, min(1, c)) * 255) for c in m["Kd"]) + (255,)
        if not tex and name.startswith(("hair", "ドリル")):
            color = (214, 66, 96, 255)  # 原始发色贴图缺失时用 Teto 发色兜底
        if not tex and name.startswith("新規材質"):
            color = (214, 66, 96, 255)
        if not tex and name in ("顔", "首"):
            color = (252, 226, 212, 255)
        if name == "hairshadow":
            verts = []
        b = tex.encode()
        out += struct.pack(">H", len(b)) + b + bytes(color) + struct.pack(">i", len(verts))
        for a, t, n in verts:
            p = [(v[a - 1][i] - mid[i]) * s for i in range(3)]
            nn = vn[n - 1] if n else (0, 0, 1)
            uv = vt[t - 1] if t else (0, 0)
            out += struct.pack(">3f3b2f", *p, *[int(max(-1, min(1, c)) * 127) for c in nn], uv[0], 1 - uv[1])
    data = zlib.compress(bytes(out), 9)
    open(os.path.join(OUT, key + ".zmdl"), "wb").write(data)
    print(key, "三角面", sum(map(len, faces.values())) // 3, "组", len(faces), "KB", len(data) // 1024)
