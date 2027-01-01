#!/usr/bin/env python3
"""
Builds the offline model pack for a GitHub Release: fetches what the app's「模型管理」page downloads,
verifies it against the sizes and SHA-256 values in the Kotlin sources, packs the Hugging Face directory
as a zip and writes the release notes.

    python3 scripts/model-release.py --out dist --notes dist-notes.md [--prefer-direct]

Sources are tried in the order ModelManager.kt / RuntimeLoader.kt list them (China mirrors first);
--prefer-direct tries the upstream host first, which is faster on GitHub-hosted runners.
"""
import argparse
import hashlib
import json
import re
import shutil
import subprocess
import zipfile
from pathlib import Path

ENGINE = Path(__file__).resolve().parent.parent / "app/src/main/java/dev/wuyx/opentts/engine"
MODEL_IMPORT = "「本地导入模型（.zip / .tar.bz2）」"
# Where each file goes in「模型管理」; keep in step with the card titles in strings.xml.
CARDS = {
    "runtime": "**推理运行库** →「引擎运行库」卡片 →「本地导入运行库（.aar）」",
    "pokka": "**语音模型** →「Pokka Mini（推荐）」卡片 →" + MODEL_IMPORT,
    "zipvoice": "**语音模型** →「标准模式」卡片 →" + MODEL_IMPORT,
    "pocket": "**语音模型** →「Pocket TTS（扩展引擎）」卡片 →" + MODEL_IMPORT,
}
# Provenance shown in the notes; revisit when a ModelSpec points at a different upstream.
SOURCES = {
    "runtime": ("[k2-fsa/sherpa-onnx v2.0.4](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4)", "Apache-2.0"),
    "pokka": ("[bgub/pokka · pokka-mini-q8](https://huggingface.co/bgub/pokka/tree/main/pokka-mini-q8)", "Apache-2.0"),
    "zipvoice": ("[zuimengqm/zipvoice-distill-zh-en-emilia](https://huggingface.co/zuimengqm/zipvoice-distill-zh-en-emilia)", "上游仓库未声明；ZipVoice 本身为 Apache-2.0"),
    "pocket": ("[k2-fsa/sherpa-onnx · tts-models](https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models)", "sherpa-onnx Apache-2.0；Kyutai Pocket TTS + Mimi 编解码器 CC-BY-4.0"),
}

NOTES = """OpenTTS「设置 → 模型管理」里 4 个可下载项的离线安装包。在线下载慢或失败时，从这里下载对应文件，再到应用里那张卡片下面点「本地导入」。

## 哪个文件导入到哪里

| 文件 | 大小 | 在「模型管理」里导入到 |
| --- | --- | --- |
{rows}

## 注意

- **顺序**：「标准模式」和「Pocket TTS」依赖推理运行库，先导入 `.aar`，再导入这两个模型。「Pokka Mini」不需要运行库，单独导入即可。
- **不要解压**：4 个文件都原样选择，应用自己解包。
- **导入按钮只在该项「未安装」时出现**：已经装过的先点卡片里的「删除运行库 / 删除模型」，再导入。
- **认卡片，不认文件名**：导入到错误的卡片会提示「压缩包里没有 … 模型」，不会损坏已有数据。
- 应用内「导入」不校验哈希，下面的 SHA-256 供自行核对。

## SHA-256

```
{hashes}
```

## 来源与许可

| 文件 | 上游 | 许可 | 是否改动 |
| --- | --- | --- | --- |
{sources}
"""


def block(text, head):
    """Text from after `head` up to the parenthesis that closes the one `head` ends with."""
    start = text.index(head) + len(head)
    depth = 1
    for i in range(start, len(text)):
        depth += {"(": 1, ")": -1}.get(text[i], 0)
        if depth == 0:
            return text[start:i]
    raise SystemExit(f"unbalanced parentheses after {head!r}")


def named(text, key):
    m = re.search(rf'\b{key} = "([^"]*)"', text)
    return m.group(1) if m else None


def strings(text):
    return re.findall(r'"([^"]*)"', text)


def expand(text, constants):
    """Resolves `$NAME` / `${NAME}` in a Kotlin string literal, e.g. URLS ending in `/$FILE_NAME`."""
    return re.sub(r"\$\{?(\w+)\}?", lambda m: constants.get(m.group(1), m.group(0)), text)


def order(urls, prefer_direct):
    """Mirrors first by default, as the app tries them; upstream first with --prefer-direct."""
    return sorted(urls, key=lambda u: ("proxy" in u or "mirror" in u) if prefer_direct else not ("proxy" in u or "mirror" in u))


def fetch(urls, out, size=None):
    """Downloads the first url that yields `size` bytes, resuming a partial file. curl is used for the system CA store."""
    if size is None:
        out.unlink(missing_ok=True)
    elif out.exists() and out.stat().st_size == size:
        return
    for url in urls:
        print(f"  downloading {url}", flush=True)
        for _ in range(3):
            # --retry rides out Hugging Face's anonymous 429s; curl resumes the partial file on each retry.
            ok = subprocess.run(["curl", "-fsSL", "-C", "-", "--connect-timeout", "20", "--max-time", "3600", "--retry", "3", "--retry-delay", "15", "-o", str(out), url]).returncode == 0
            if ok and (size is None or out.stat().st_size == size):
                return
            print("    retrying", flush=True)
        out.unlink(missing_ok=True)  # a bad source must not poison the next one
    raise SystemExit(f"download failed: {out.name}")


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def zip_dir(src, dest, top):
    """Deterministic zip (sorted entries, fixed timestamp), so the same content always gives the same SHA-256."""
    with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED) as zf:
        for p in sorted(x for x in src.rglob("*") if x.is_file()):
            info = zipfile.ZipInfo(f"{top}/{p.relative_to(src).as_posix()}", date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            zf.writestr(info, p.read_bytes())


def archive(out, prefer_direct, urls, file_name, size, expected):
    """One upstream archive that must match the app's size and SHA-256 exactly."""
    path = out / file_name
    fetch(order(urls, prefer_direct), path, size)
    digest = sha256(path)
    if digest != expected.lower():
        path.unlink(missing_ok=True)
        raise SystemExit(f"{file_name}: SHA-256 {digest} does not match the value in the Kotlin source ({expected})")
    return path


def remote_dir(out, prefer_direct, spec):
    """A model that lives as a directory upstream: every file is fetched and checked against the tree listing."""
    rd = block(spec, "remoteDir = RemoteDir(")
    repo, subdir = named(rd, "repo"), named(rd, "subdir")
    bases = order(strings(block(rd, "bases = listOf(")), prefer_direct)
    tree = out / "tree.json"
    fetch([f"{b}/api/models/{repo}/tree/main/{subdir}?recursive=true" for b in bases], tree)
    entries = [e for e in json.loads(tree.read_text()) if e.get("type") == "file" and e["path"].startswith(subdir + "/")]
    tree.unlink()
    folder = out / subdir
    for e in entries:
        rel = e["path"][len(subdir) + 1:]
        if ".." in rel:
            continue
        target = folder / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        fetch([f"{b}/{repo}/resolve/main/{e['path']}" for b in bases], target, e["size"])
        data = target.read_bytes()
        if e.get("lfs"):
            ok = hashlib.sha256(data).hexdigest() == e["lfs"]["oid"]
        else:
            h = hashlib.sha1()
            h.update(f"blob {len(data)}\0".encode())
            h.update(data)
            ok = h.hexdigest() == e["oid"]
        if not ok:
            raise SystemExit(f"{rel}: does not match the upstream hash")
    # The app refuses to import a pack whose slots are not all there, so neither do we.
    slots = [strings(m.group(1)) for m in re.finditer(r"listOf\(([^()]*)\)", block(spec, "slots = listOf("))]
    missing = [s[0] for s in slots if not any((folder / n).is_file() for n in s)]
    if missing:
        raise SystemExit(f"{subdir} is missing {missing}: ModelSpec slots no longer match the upstream directory")
    zipped = out / f"{subdir}.zip"
    zip_dir(folder, zipped, subdir)
    shutil.rmtree(folder)
    print(f"  packed {len(entries)} files into {zipped.name}", flush=True)
    return zipped, len(entries)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", type=Path, required=True, help="directory for the release assets")
    ap.add_argument("--notes", type=Path, required=True, help="where to write the release notes (Markdown)")
    ap.add_argument("--prefer-direct", action="store_true", help="try upstream hosts before the China mirrors")
    args = ap.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    rl = (ENGINE / "RuntimeLoader.kt").read_text()
    mm = (ENGINE / "ModelManager.kt").read_text()

    def model(const):
        return block(mm, f"val {const} = ModelSpec(")

    def spec_archive(key, const):
        b = model(const)
        file_name = named(b, "fileName")
        return archive(args.out, args.prefer_direct, strings(block(b, "urls = listOf(")), file_name, int(re.search(r"size = (\d+)L", b).group(1)), named(b, "sha256"))

    print("runtime", flush=True)
    file_name = named(rl, "FILE_NAME")
    runtime = archive(args.out, args.prefer_direct, [expand(u, {"FILE_NAME": file_name}) for u in strings(block(rl, "URLS = listOf("))], file_name, int(re.search(r"AAR_SIZE = (\d+)L", rl).group(1)), named(rl, "AAR_SHA256"))
    print("pokka", flush=True)
    pokka, count = remote_dir(args.out, args.prefer_direct, model("POKKA"))
    print("zipvoice", flush=True)
    zipvoice = spec_archive("zipvoice", "ZIPVOICE")
    print("pocket", flush=True)
    pocket = spec_archive("pocket", "POCKET")

    pack = [("runtime", runtime, "原文件"), ("pokka", pokka, f"上游是目录，{count} 个文件原样打包成 zip，包内含 LICENSES / ATTRIBUTION"), ("zipvoice", zipvoice, "原文件"), ("pocket", pocket, "原文件")]
    mb = lambda p: f"{p.stat().st_size / 1e6:.1f} MB"
    args.notes.write_text(NOTES.format(
        rows="\n".join(f"| `{p.name}` | {mb(p)} | {CARDS[k]} |" for k, p, _ in pack),
        hashes="\n".join(f"{sha256(p)}  {p.name}" for _, p, _ in pack),
        sources="\n".join(f"| `{p.name}` | {SOURCES[k][0]} | {SOURCES[k][1]} | {change} |" for k, p, change in pack),
    ), encoding="utf-8")
    for _, p, _ in pack:
        print(f"{sha256(p)}  {p.name}  {mb(p)}")
    print(f"notes: {args.notes}")


if __name__ == "__main__":
    main()
