#!/usr/bin/env python3
"""Reproducible embedded static ARM64 ADB client build (pure Go stdlib, zero external modules)."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys

GO_VERSION = 'go1.26.8'
REPO = Path(__file__).resolve().parents[1]


def resolve_go(root: Path, explicit_go: Path | None) -> Path:
    if explicit_go is not None:
        return explicit_go.resolve()
    exe = 'go.exe' if sys.platform == 'win32' else 'go'
    candidates = [
        root / 'go' / 'bin' / exe,
        REPO / 'app' / 'build' / 'embeddedMagpieCache' / 'go' / 'bin' / exe,
    ]
    for candidate in candidates:
        if candidate.is_file():
            return candidate.resolve()
    # Reuse build_embedded_tsnet's downloader if cache was cleaned.
    sys.path.insert(0, str(REPO / 'scripts'))
    import build_embedded_tsnet  # type: ignore
    return build_embedded_tsnet.resolve_go(root, None)


def main() -> None:
    cli = argparse.ArgumentParser()
    cli.add_argument('--work', type=Path, required=True)
    cli.add_argument('--jni', type=Path, required=True)
    cli.add_argument('--assets', type=Path, required=True)
    cli.add_argument('--go', type=Path)
    cli.add_argument('--host-test', action='store_true')
    args = cli.parse_args()

    root = args.work.resolve()
    root.mkdir(parents=True, exist_ok=True)
    go = resolve_go(root, args.go)

    env = dict(os.environ, GOTOOLCHAIN='local', GOWORK='off', CGO_ENABLED='0')
    env.pop('GOOS', None)
    env.pop('GOARCH', None)
    version = subprocess.check_output([str(go), 'version'], env=env, text=True).split()
    if version[:3] != ['go', 'version', GO_VERSION]:
        raise SystemExit(f'embedded-adb requires {GO_VERSION}, got {" ".join(version[:3])}')

    source = REPO / 'native' / 'embedded-adb'
    if args.host_test:
        subprocess.run([str(go), 'test', './...'], check=True, cwd=source, env=env)

    env.update(GOOS='android', GOARCH='arm64')
    out = args.jni.resolve() / 'arm64-v8a' / 'libnexo_adb_exec.so'
    out.parent.mkdir(parents=True, exist_ok=True)
    staged = root / 'libnexo_adb_exec.so'
    subprocess.run(
        [
            str(go),
            'build',
            '-buildvcs=false',
            '-trimpath',
            '-ldflags',
            '-s -w',
            '-o',
            str(staged),
            '.',
        ],
        check=True,
        cwd=source,
        env=env,
    )

    notices = args.assets.resolve() / 'licenses' / 'embedded-adb'
    if notices.exists():
        shutil.rmtree(notices)
    notices.mkdir(parents=True, exist_ok=True)
    go_license = go.parent.parent / 'LICENSE'
    if go_license.is_file():
        shutil.copyfile(go_license, notices / 'GO-LICENSE.txt')
    shutil.copyfile(staged, out)


if __name__ == '__main__':
    main()
