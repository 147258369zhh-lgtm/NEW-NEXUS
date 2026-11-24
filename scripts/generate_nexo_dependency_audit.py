#!/usr/bin/env python3
"""Generate a per-file import audit for the Nexo migration baseline."""

from __future__ import annotations

import csv
import re
import argparse
import hashlib
import json
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
SOURCE_ROOTS = (
    ROOT / "app" / "src" / "main" / "kotlin" / "io" / "github" / "mangi" / "nexo",
    ROOT / "kernel-api" / "src" / "main" / "kotlin" / "io" / "github" / "zhh_lgtm" / "nexo",
    ROOT / "application-api" / "src" / "main" / "kotlin" / "io" / "github" / "zhh_lgtm" / "nexo",
)
OUTPUT = ROOT / "build" / "reports" / "nexo-dependencies" / "imports.csv"

PROJECT_IMPORT = re.compile(r"^\s*import\s+(io\.github\.(?:mangi\.(?:nexo|eta)|zhh_lgtm\.nexo)\.[A-Za-z0-9_.*]+)")
PACKAGE = re.compile(r"^\s*package\s+([A-Za-z0-9_.]+)")

LAYER = {
    "agent": "runtime",
    "data": "data",
    "fork": "feature",
    "hook": "system-adapter",
    "ui": "presentation",
    "core": "shared-infrastructure",
    "config": "configuration",
    "systemizer": "system-adapter",
}

FORBIDDEN = {
    ("runtime", "presentation"),
    ("data", "presentation"),
    ("data", "runtime"),
    ("data", "feature"),
    ("feature", "presentation"),
    ("system-adapter", "presentation"),
    ("system-adapter", "feature"),
}


def classify(source_layer: str, target_layer: str) -> str:
    if source_layer == target_layer:
        return "same-layer"
    if (source_layer, target_layer) in FORBIDDEN:
        return "forbidden-reverse-dependency"
    if source_layer == "presentation" and target_layer in {"runtime", "data", "feature"}:
        return "baseline-ui-direct-dependency"
    return "cross-layer-review"


def project_section(package_name: str) -> str:
    if package_name.startswith("io.github.mangi.nexo."):
        return package_name.removeprefix("io.github.mangi.nexo.").split(".", 1)[0]
    if package_name.startswith("io.github.zhh_lgtm.nexo.kernel."):
        return "kernel-api"
    if package_name.startswith("io.github.zhh_lgtm.nexo.application."):
        return "application-api"
    return package_name.split(".", 1)[0] if package_name else ""


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=OUTPUT)
    parser.add_argument('--baseline', default='unversioned-working-copy')
    args = parser.parse_args()
    output_path = args.output.resolve()
    source_digest = hashlib.sha256()
    scanned = 0
    rows: list[dict[str, object]] = []
    for source_root in SOURCE_ROOTS:
        if not source_root.exists():
            continue
        for file in sorted(source_root.rglob("*.kt")):
            raw = file.read_bytes().replace(b'\r\n', b'\n')
            source_digest.update(file.relative_to(ROOT).as_posix().encode('utf-8') + b'\0' + raw + b'\0')
            scanned += 1
            lines = raw.decode('utf-8').splitlines()
            package_name = next((match.group(1) for line in lines if (match := PACKAGE.match(line))), "")
            source_section = project_section(package_name)
            source_layer = {
                "kernel-api": "kernel-contract",
                "application-api": "application-contract",
            }.get(source_section, LAYER.get(source_section, "unknown"))
            for line_number, line in enumerate(lines, start=1):
                match = PROJECT_IMPORT.match(line)
                if not match:
                    continue
                target_section = project_section(match.group(1))
                target_layer = {'kernel-api': 'kernel-contract', 'application-api': 'application-contract'}.get(
                    target_section, LAYER.get(target_section, "unknown"))
                rows.append(
                    {
                        "source_file": file.relative_to(ROOT).as_posix(),
                        "line": line_number,
                        "source_package": package_name,
                        "source_section": source_section,
                        "source_layer": source_layer,
                        "target_section": target_section,
                        "target_layer": target_layer,
                        "classification": classify(source_layer, target_layer),
                        "imported_project_package": line.strip().removeprefix("import ").strip(),
                    }
                )

    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", encoding="utf-8", newline="") as output:
        writer = csv.DictWriter(output, fieldnames=list(rows[0]) if rows else [
            "source_file", "line", "source_package", "source_section", "source_layer",
            "target_section", "target_layer", "classification", "imported_project_package",
        ])
        writer.writeheader()
        writer.writerows(rows)

    metadata = {
        'generated_at_utc': datetime.now(timezone.utc).isoformat(),
        'baseline_label': args.baseline,
        'scanned_kotlin_files': scanned,
        'source_tree_sha256': source_digest.hexdigest(),
        'script_sha256': hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
        'csv_sha256': hashlib.sha256(output_path.read_bytes()).hexdigest(),
        'import_records': len(rows),
        'classification': dict(Counter(row['classification'] for row in rows)),
        'scope': 'import statements only; fully qualified expressions and reflection are not covered',
    }
    output_path.with_suffix('.metadata.json').write_text(json.dumps(metadata, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(metadata, ensure_ascii=False, indent=2))
    print(f"Wrote {len(rows)} imports to {output_path}")


if __name__ == "__main__":
    main()
