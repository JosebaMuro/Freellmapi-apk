#!/usr/bin/env python3
"""Download a Node.js build for Android from the Termux package repository and
stage it as APK native libraries.

Android (API 29+) only lets an app execute files that the package installer
extracted into its native library directory, and the installer only extracts
files named lib*.so. So the node executable is stored as ``libnode_exec.so``
and every shared library it needs is stored as ``libtx_<soname>.so``. At
runtime the app symlinks the original sonames to those files and points
LD_LIBRARY_PATH at the symlink directory, so the Termux binaries run unmodified.

Usage: fetch_termux_node.py --abi arm64-v8a --jnilibs app/src/main/jniLibs \
                            --map-out app/src/main/assets/nodelibs/arm64-v8a.txt
"""
import argparse
import io
import lzma
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request

REPO = "https://packages.termux.dev/apt/termux-main"
ABI_TO_ARCH = {
    "arm64-v8a": "aarch64",
    "armeabi-v7a": "arm",
    "x86_64": "x86_64",
    "x86": "i686",
}
PREFIX = "data/data/com.termux/files/usr"
# Libraries that Android itself provides to every process.
SYSTEM_LIBS = {
    "libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libz.so",
}


def fetch(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "freellmapi-apk-build"})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=120) as r:
                return r.read()
        except Exception as exc:  # noqa: BLE001
            if attempt == 3:
                raise
            print(f"retry {url}: {exc}", file=sys.stderr)
    raise RuntimeError("unreachable")


def parse_packages(text: str) -> dict:
    pkgs = {}
    for block in text.split("\n\n"):
        fields = {}
        for line in block.splitlines():
            if ":" in line and not line.startswith(" "):
                k, v = line.split(":", 1)
                fields[k.strip()] = v.strip()
        if "Package" in fields:
            pkgs[fields["Package"]] = fields
    return pkgs


def dep_names(field: str) -> list:
    out = []
    for part in field.split(","):
        alt = part.split("|")[0].strip()
        name = re.sub(r"\s*\(.*\)", "", alt).strip()
        if name:
            out.append(name)
    return out


def extract_deb(data: bytes, dest: str) -> None:
    """Minimal `ar` reader: extract data.tar.* of a .deb into dest."""
    assert data[:8] == b"!<arch>\n", "not a deb"
    pos = 8
    while pos < len(data):
        header = data[pos:pos + 60]
        name = header[:16].decode().strip().rstrip("/")
        size = int(header[48:58].decode().strip())
        body = data[pos + 60:pos + 60 + size]
        pos += 60 + size + (size % 2)
        if name.startswith("data.tar"):
            if name.endswith(".xz"):
                body = lzma.decompress(body)
                mode = "r:"
            elif name.endswith(".gz"):
                mode = "r:gz"
            elif name.endswith(".zst"):
                body = subprocess.run(["zstd", "-dc"], input=body, check=True,
                                      capture_output=True).stdout
                mode = "r:"
            else:
                mode = "r:"
            with tarfile.open(fileobj=io.BytesIO(body), mode=mode) as tf:
                tf.extractall(dest, filter="tar")
            return
    raise RuntimeError("no data.tar in deb")


def needed(path: str) -> list:
    out = subprocess.run(["readelf", "-dW", path], check=True, capture_output=True,
                         text=True).stdout
    return re.findall(r"\(NEEDED\)\s+Shared library: \[([^\]]+)\]", out)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--abi", required=True, choices=sorted(ABI_TO_ARCH))
    ap.add_argument("--package", default="nodejs-lts")
    ap.add_argument("--jnilibs", required=True)
    ap.add_argument("--map-out", required=True)
    args = ap.parse_args()

    arch = ABI_TO_ARCH[args.abi]
    index = fetch(f"{REPO}/dists/stable/main/binary-{arch}/Packages").decode()
    pkgs = parse_packages(index)

    # Resolve the package and its dependencies recursively.
    todo, seen = [args.package], []
    while todo:
        name = todo.pop()
        if name in seen:
            continue
        if name not in pkgs:
            print(f"warning: dependency {name} not in index, skipped", file=sys.stderr)
            continue
        seen.append(name)
        todo.extend(dep_names(pkgs[name].get("Depends", "")))
    print(f"[{args.abi}] {args.package} {pkgs[args.package]['Version']} with deps: "
          f"{', '.join(seen[1:])}")

    root = tempfile.mkdtemp(prefix=f"termux-{arch}-")
    for name in seen:
        extract_deb(fetch(f"{REPO}/{pkgs[name]['Filename']}"), root)

    usr = os.path.join(root, PREFIX)
    libdir = os.path.join(usr, "lib")
    node = os.path.realpath(os.path.join(usr, "bin", "node"))
    if not os.path.isfile(node):
        sys.exit("node binary not found in package")

    # Map soname -> file inside the extracted tree.
    by_name = {}
    for fn in os.listdir(libdir):
        p = os.path.join(libdir, fn)
        if ".so" in fn and os.path.isfile(p):
            by_name[fn] = os.path.realpath(p)

    out_dir = os.path.join(args.jnilibs, args.abi)
    shutil.rmtree(out_dir, ignore_errors=True)
    os.makedirs(out_dir)
    shutil.copy(node, os.path.join(out_dir, "libnode_exec.so"))

    mapping, queue = {}, needed(node)
    while queue:
        so = queue.pop()
        if so in mapping or so in SYSTEM_LIBS:
            continue
        src = by_name.get(so)
        if src is None:
            sys.exit(f"cannot resolve shared library {so} (add it to SYSTEM_LIBS if Android provides it)")
        target = "libtx_" + re.sub(r"[^A-Za-z0-9]", "_", so.removeprefix("lib")) + ".so"
        shutil.copy(src, os.path.join(out_dir, target))
        mapping[so] = target
        queue.extend(needed(src))

    os.makedirs(os.path.dirname(args.map_out), exist_ok=True)
    with open(args.map_out, "w") as f:
        f.write(f"# node {pkgs[args.package]['Version']} from Termux ({arch})\n")
        for so, target in sorted(mapping.items()):
            f.write(f"{so} {target}\n")

    # The CA bundle shipped by Termux, used for SSL_CERT_FILE at runtime.
    # Falls back to the build machine's Mozilla bundle when Termux's is absent.
    assets = os.path.dirname(os.path.dirname(args.map_out))
    for ca in (os.path.join(usr, "etc", "tls", "cert.pem"),
               "/etc/ssl/certs/ca-certificates.crt"):
        if os.path.isfile(ca):
            shutil.copy(ca, os.path.join(assets, "cacert.pem"))
            break

    total = sum(os.path.getsize(os.path.join(out_dir, f)) for f in os.listdir(out_dir))
    print(f"[{args.abi}] staged {len(mapping)} libraries + node, {total / 1e6:.1f} MB")
    shutil.rmtree(root, ignore_errors=True)


if __name__ == "__main__":
    main()
