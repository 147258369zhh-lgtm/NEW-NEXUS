#!/usr/bin/env python3
"""Reproducible embedded Tailscale (tsnet) ARM64 worker build & dependency notices."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import zipfile

GO_VERSION = 'go1.26.8'
REPO = Path(__file__).resolve().parents[1]
GO_ARCHIVES = {
    'win32': ('windows-amd64.zip', 'b92c3b2adae85a11ba71fe7216daf0d84e82af4c8ab6c5625807f28622043a59'),
    'linux': ('linux-amd64.tar.gz', 'd0f743b33e8d8945e6b1f432edd15785c70507121d6e2a723b21285eddf8b57b'),
}


def verify(path: Path, digest: str) -> None:
    with path.open('rb') as src:
        actual = hashlib.file_digest(src, 'sha256').hexdigest()
    if actual != digest:
        raise SystemExit(f'Checksum mismatch: {path.name}; delete that cached archive and retry.')


def fetch(path: Path, url: str, digest: str) -> Path:
    if not path.exists():
        partial = path.with_suffix(path.suffix + '.part')
        subprocess.run(['curl', '-fLsS', '--retry', '2', '--max-time', '300', url, '-o', str(partial)], check=True)
        verify(partial, digest)
        partial.replace(path)
    verify(path, digest)
    return path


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
    spec = GO_ARCHIVES.get(sys.platform)
    if spec is None:
        raise SystemExit('Supply the pinned Go compiler path with --go or NEXO_MAGPIE_GO on this host.')
    name = f'{GO_VERSION}.{spec[0]}'
    archive = fetch(root / name, f'https://go.dev/dl/{name}', spec[1])
    if name.endswith('.zip'):
        with zipfile.ZipFile(archive) as src:
            src.extractall(root)
    else:
        with tarfile.open(archive) as src:
            src.extractall(root, filter='data')
    return (root / 'go' / 'bin' / exe).resolve()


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

    env = dict(os.environ, GOTOOLCHAIN='local', GOWORK='off', GOFLAGS='-mod=readonly', CGO_ENABLED='0')
    env.pop('GOOS', None)
    env.pop('GOARCH', None)
    version = subprocess.check_output([str(go), 'version'], env=env, text=True).split()
    if version[:3] != ['go', 'version', GO_VERSION]:
        raise SystemExit(f'embedded-tsnet requires {GO_VERSION}, got {" ".join(version[:3])}')

    source = REPO / 'native' / 'embedded-tsnet'
    if args.host_test:
        subprocess.run([str(go), 'test', './...'], check=True, cwd=source, env=env)

    env.update(GOOS='android', GOARCH='arm64')
    out = args.jni.resolve() / 'arm64-v8a' / 'libnexo_tsnet_exec.so'
    out.parent.mkdir(parents=True, exist_ok=True)
    staged = root / 'libnexo_tsnet_exec.so'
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

    notices = args.assets.resolve() / 'licenses' / 'embedded-tsnet'
    if notices.exists():
        shutil.rmtree(notices)
    notices.mkdir(parents=True, exist_ok=True)
    output = subprocess.check_output(
        [
            str(go),
            'list',
            '-deps',
            '-f',
            '{{if .Module}}{{.Module.Path}}{{"\t"}}{{.Module.Version}}{{"\t"}}{{.Module.Dir}}{{end}}',
            '.',
        ],
        cwd=source,
        env=env,
        text=True,
    )
    for line in sorted(set(output.splitlines()) - {''}):
        module, mod_version, directory = line.split('\t')
        if not directory:
            continue
        target = notices.joinpath(*module.split('/'))
        target.mkdir(parents=True, exist_ok=True)
        (target / 'VERSION.txt').write_text((mod_version or 'local') + '\n', encoding='utf-8')
        current = Path(directory)
        if current.is_dir():
            for item in current.iterdir():
                if item.is_file() and item.name.upper().startswith(
                    ('LICENSE', 'COPYING', 'NOTICE', 'THIRD_PARTY_NOTICES', 'PATENTS')
                ):
                    shutil.copyfile(item, target / item.name)
    go_license = go.parent.parent / 'LICENSE'
    if go_license.is_file():
        shutil.copyfile(go_license, notices / 'GO-LICENSE.txt')
    shutil.copyfile(staged, out)


if __name__ == '__main__':
    main()
