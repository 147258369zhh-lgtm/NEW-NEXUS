#!/usr/bin/env python3
"""Inventory or enforce reviewed product-name exceptions in an APK. Requires SDK Build Tools."""

import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import gzip
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import zipfile
import zlib


# Includes standalone names, separator-delimited IDs and camel-case identifier components.
# The left boundary avoids matching words such as "metadata" and "beta".
RETIRED_PACKAGE_TOKEN = re.compile(r"fuck[./]andes", re.I)
TERM = re.compile(
    r"(?:(?<![a-zA-Z0-9])(?i:eta|nexa|nexus)|(?<=[a-z0-9])(?:E(?i:ta)|N(?i:exa|exus)))"
    r"(?=$|[^a-zA-Z0-9]|[A-Z][a-z])"
    r"|(?:(?<![A-Za-z0-9_])(?i:fuck[./]andes)|(?<=L)(?<![A-Za-z0-9_]L)(?i:fuck/andes))"
    r"(?=$|[^A-Za-z0-9_])"
)
TEXT_SUFFIXES = {".txt", ".md", ".json", ".js", ".mjs", ".html", ".css", ".xml",
                 ".yaml", ".yml", ".csv", ".toml", ".properties", ".sh", ".py", ".list"}
DEX_ENTRY = re.compile(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex")
DEX_SCAN_ENTRY = re.compile(r"classes[0-9]*\.dex")
CLASS_DESCRIPTOR = re.compile(r"L[^;.\[\s/]+(?:/[^;.\[\s/]+)*;")
CLASS_CHECKSUM = re.compile(r"-?[a-f0-9]{1,16}")
SHA256 = re.compile(r"[a-f0-9]{64}")
CATALOG_ENTRY = "assets/catalog/models-dev-api.json.gzip"
CATALOG_MAX_COMPRESSED = 8 * 1024 * 1024
CATALOG_MAX_DECOMPRESSED = 32 * 1024 * 1024
DEFAULT_ALLOWLIST = Path(__file__).with_name("apk-brand-allowlist.json")
JSON_KINDS = {"catalog-json-key", "catalog-json-value"}
DEX_KINDS = {"dex", "dex-checksum-descriptor"}
KINDS = JSON_KINDS | DEX_KINDS | {"zip-name", "plain-text", "public-suffix-database",
                                  "aapt2-strings", "aapt2-resources", "aapt2-xmlstrings", "aapt2-xmltree"}


def category(path, value):
    lower = value.lower()
    if path == "assets/PublicSuffixDatabase.list":
        return "upstream-public-suffix-rule"
    if "driveeta" in lower:
        return "material-icon-name-candidate"
    if re.search(r"&eta[;=]", value, re.I):
        return "html-character-reference-candidate"
    if "new-nexus" in lower:
        return "old-repository-link-or-name"
    if "katex" in path.lower() or r"\eta" in lower:
        return "math-or-upstream-candidate"
    if "license" in path.lower() or "notice" in path.lower():
        return "license-or-notice-candidate"
    if "eta ai" in lower:
        return "upstream-attribution-candidate"
    if any(term in lower for term in ("eta-", "eta_", "_eta", "nexus-", "nexus_",
                                      "nexa-", "nexa_", "nexus://", "nexa://")):
        return "protocol-storage-or-identifier-candidate"
    return "requires-review"


def value_digest(text):
    return hashlib.sha256(text.encode("utf-8", "surrogatepass")).hexdigest()


def hits(text, kind, path, location, result, *, json_pointer=None):
    checksum = None
    for match in TERM.finditer(text):
        if checksum is None:
            checksum = value_digest(text)
        start, end = match.span()
        context = text[max(0, start - 70):end + 70]
        hit = {"kind": kind, "entry": path, "location": location, "column": start + 1,
               "token": match.group(), "context": context, "value_sha256": checksum,
               "category": category(path, context)}
        if json_pointer is not None:
            hit["json_pointer"] = json_pointer
        result.append(hit)


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"duplicate JSON key: {key!r}")
        result[key] = value
    return result


def invalid_json_constant(constant):
    raise ValueError(f"invalid JSON constant: {constant}")


def parse_json(data):
    return json.loads(data, object_pairs_hook=unique_object, parse_constant=invalid_json_constant)


def dex_hits(value, entry, location, result):
    # D8 embeds a changing map of class descriptors to hexadecimal checksums in Debug builds.
    # Audit each decoded descriptor independently so one approved name cannot excuse another.
    if value.startswith("~~~{"):
        try:
            descriptors = parse_json(value[3:])
        except ValueError as error:
            raise ValueError(f"invalid D8 checksum map in {entry} {location}: {error}") from error
        if not isinstance(descriptors, dict) or any(
            not CLASS_DESCRIPTOR.fullmatch(key) or not isinstance(checksum, str)
            or not CLASS_CHECKSUM.fullmatch(checksum)
            for key, checksum in descriptors.items()
        ):
            raise ValueError(f"invalid D8 checksum descriptors in {entry} {location}")
        for descriptor in descriptors:
            hits(descriptor, "dex-checksum-descriptor", entry, location, result)
        return
    hits(value, "dex", entry, location, result)


def json_hits(value, pointer, result):
    if isinstance(value, dict):
        for key, child in value.items():
            child_pointer = pointer + "/" + key.replace("~", "~0").replace("/", "~1")
            hits(key, "catalog-json-key", CATALOG_ENTRY, child_pointer, result, json_pointer=child_pointer)
            json_hits(child, child_pointer, result)
    elif isinstance(value, list):
        for index, child in enumerate(value):
            json_hits(child, f"{pointer}/{index}", result)
    elif isinstance(value, str):
        hits(value, "catalog-json-value", CATALOG_ENTRY, pointer, result, json_pointer=pointer)


def scan_catalog(archive, entry, result):
    if entry.file_size > CATALOG_MAX_COMPRESSED:
        raise ValueError(f"compressed catalog exceeds {CATALOG_MAX_COMPRESSED} bytes: {entry.filename}")
    try:
        with archive.open(entry) as raw, gzip.GzipFile(fileobj=raw) as stream:
            data = stream.read(CATALOG_MAX_DECOMPRESSED + 1)
        if len(data) > CATALOG_MAX_DECOMPRESSED:
            raise ValueError(f"decompressed catalog exceeds {CATALOG_MAX_DECOMPRESSED} bytes")
        catalog = parse_json(data.decode("utf-8"))
        if not isinstance(catalog, dict) or not catalog or any(
            not isinstance(provider, dict) or not isinstance(provider.get("models"), dict)
            or any(not isinstance(model, dict) for model in provider["models"].values())
            for provider in catalog.values()
        ):
            raise ValueError("expected a provider map with nested model maps")
        json_hits(catalog, "", result)
    except (OSError, EOFError, RecursionError, ValueError, zlib.error) as error:
        raise ValueError(f"catalog scan failed for {entry.filename}: {error}") from error


def load_allowlist(path):
    document = parse_json(path.read_text(encoding="utf-8"))
    if not isinstance(document, dict) or document.keys() != {"schema", "rules"} or (
        type(document["schema"]) is not int or document["schema"] != 1 or not isinstance(document["rules"], list)
    ):
        raise ValueError("allowlist must declare schema 1 and an array of rules")
    selectors, ids = {}, set()
    required = {"id", "kind", "entry", "source", "reason"}
    optional = {"values", "value_sha256s", "json_pointer"}
    for index, rule in enumerate(document["rules"], 1):
        label = f"allowlist rule {index}"
        if not isinstance(rule, dict) or not required <= rule.keys() <= required | optional:
            raise ValueError(f"{label} has wrong or missing fields")
        if any(not isinstance(rule[key], str) or not rule[key].strip() for key in required):
            raise ValueError(f"{label} must have non-empty strings for id, kind, entry, source and reason")
        label = f"{label} ({rule['id']})"
        kind, entry = rule["kind"], rule["entry"]
        if rule["id"] in ids:
            raise ValueError(f"{label} has a duplicate id")
        ids.add(rule["id"])
        if kind not in KINDS:
            raise ValueError(f"{label} has an unknown scan kind")
        if kind in DEX_KINDS:
            if entry != "classes*.dex" and not DEX_ENTRY.fullmatch(entry):
                raise ValueError(f"{label} must name a DEX entry or the classes*.dex selector")
        elif any(part in ("", ".", "..") for part in entry.split("/")) or any(c in entry for c in "*?[]\\"):
            raise ValueError(f"{label} must name a literal normalized APK entry")
        if kind in JSON_KINDS:
            pointer = rule.get("json_pointer")
            if entry != CATALOG_ENTRY or not isinstance(pointer, str) or not pointer.startswith("/") \
                    or re.search(r"~(?![01])", pointer):
                raise ValueError(f"{label} must specify the exact catalog entry and a JSON pointer")
        elif "json_pointer" in rule:
            raise ValueError(f"{label} can only use a JSON pointer for a catalog hit")
        values, hashes = rule.get("values", []), rule.get("value_sha256s", [])
        if not isinstance(values, list) or not isinstance(hashes, list) or not (values or hashes):
            raise ValueError(f"{label} must list exact values or complete value SHA-256 hashes")
        if any(not isinstance(value, str) or not TERM.search(value) for value in values):
            raise ValueError(f"{label} contains a value without a matching token")
        if any(not isinstance(value, str) or not SHA256.fullmatch(value) for value in hashes):
            raise ValueError(f"{label} contains an invalid SHA-256")
        for checksum in [*map(value_digest, values), *hashes]:
            selector = (kind, entry, rule.get("json_pointer"), checksum)
            other = selectors.get(selector)
            if other is None and kind in DEX_KINDS:
                prefix = (kind, "classes*.dex", None, checksum)
                if entry == "classes*.dex":
                    other = next((item for key, item in selectors.items()
                                  if key[0] == kind and key[3] == checksum), None)
                else:
                    other = selectors.get(prefix)
            if other is not None:
                raise ValueError(f"{label} overlaps an exact value in rule {other['id']}")
            selectors[selector] = {key: rule[key] for key in ("id", "source", "reason")}
    return selectors


def audit(report, allowlist, path):
    approved, unknown = 0, 0
    rules_used = Counter()
    for hit in report["candidates"]:
        kind, entry, checksum = hit["kind"], hit["entry"], hit["value_sha256"]
        if RETIRED_PACKAGE_TOKEN.fullmatch(hit["token"]):
            rule = None
        else:
            rule = allowlist.get((kind, entry, hit.get("json_pointer"), checksum))
            if rule is None and kind in DEX_KINDS and DEX_ENTRY.fullmatch(entry):
                rule = allowlist.get((kind, "classes*.dex", None, checksum))
        if rule is None:
            unknown += 1
            hit["review"] = "unapproved"
        else:
            approved += 1
            rules_used[rule["id"]] += 1
            hit.update(review="approved", rule=rule)
    report["audit"] = {"status": "failed" if unknown else "passed", "allowlist": str(path),
                       "approved_hits": approved, "unapproved_hits": unknown, "hits_by_rule": rules_used}
    return unknown


def dex_strings(data):
    if data[:4] != b"dex\n" or data[7:8] != b"\0" or len(data) < 112:
        raise ValueError("unrecognized DEX header")
    size, header_size, endian = struct.unpack_from("<III", data, 32)
    if size != len(data) or header_size != 112 or endian != 0x12345678:
        raise ValueError("unsupported DEX layout or byte order")
    count, table = struct.unpack_from("<II", data, 56)
    if table + count * 4 > len(data):
        raise ValueError("string_ids outside DEX")
    for index in range(count):
        offset = struct.unpack_from("<I", data, table + index * 4)[0]
        pos = offset
        units = 0
        for shift in range(0, 35, 7):
            byte = data[pos]
            pos += 1
            units |= (byte & 127) << shift
            if not byte & 128:
                break
        else:
            raise ValueError(f"invalid string length at offset {offset}")
        end = data.index(b"\0", pos)
        raw = data[pos:end]
        # DEX encodes NUL as C0 80 and supplementary characters as pairs of UTF-16 surrogates.
        value = raw.replace(b"\xc0\x80", b"\0").decode("utf-8", "surrogatepass")
        if len(value) != units:
            raise ValueError(f"UTF-16 length mismatch at string_ids[{index}]")
        if b"\xed" in raw:
            value = value.encode("utf-16le", "surrogatepass").decode("utf-16le", "surrogatepass")
        yield index, offset, value


def find_aapt2(argument):
    if argument:
        path = Path(argument).resolve(strict=True)
        return str(path)
    if command := shutil.which("aapt2"):
        return command
    sdk = os.getenv("ANDROID_SDK_ROOT") or os.getenv("ANDROID_HOME")
    if sdk:
        candidates = []
        for version in (Path(sdk) / "build-tools").glob("*"):
            exe = version / ("aapt2.exe" if os.name == "nt" else "aapt2")
            if exe.is_file() and re.fullmatch(r"\d+(?:\.\d+)*", version.name):
                candidates.append((tuple(map(int, version.name.split("."))), exe))
        if candidates:
            return str(max(candidates)[1])
    raise ValueError("pass --aapt2 or set ANDROID_SDK_ROOT to an installed SDK")


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def looks_textual(head):
    if head.startswith((b"\xff\xfe", b"\xfe\xff")):
        return "utf-16"
    if any(byte < 32 and byte not in (9, 10, 12, 13) for byte in head):
        return None
    return "utf-8-sig"


def scan(apk, aapt2, jobs):
    checksum = digest(apk)
    result, binary, xml = [], [], []
    counts = Counter()
    with zipfile.ZipFile(apk) as archive:
        entries = archive.infolist()
        if len(entries) != len({i.filename for i in entries}):
            raise ValueError("duplicate ZIP paths prevent unambiguous aapt2 lookup")
        if not {"AndroidManifest.xml", "resources.arsc", "classes.dex"}.issubset(archive.namelist()):
            raise ValueError("expected AndroidManifest.xml, resources.arsc, and classes.dex")
        for entry in entries:
            path = entry.filename
            counts["zip_names"] += 1
            hits(path, "zip-name", path, "name", result)
            if entry.is_dir() or path == "resources.arsc":
                continue
            if DEX_SCAN_ENTRY.fullmatch(path):
                counts["dex_files"] += 1
                for index, offset, value in dex_strings(archive.read(entry)):
                    counts["dex_strings"] += 1
                    dex_hits(value, path, f"string_ids[{index}]@0x{offset:x}", result)
                continue
            if path == CATALOG_ENTRY:
                scan_catalog(archive, entry, result)
                counts["gzip_json_catalogs"] += 1
                continue
            if path == "assets/PublicSuffixDatabase.list":
                data = archive.read(entry)
                pos = 0
                for section in ("rules", "exceptions"):
                    length, = struct.unpack_from(">I", data, pos)
                    pos += 4
                    end = pos + length
                    if end > len(data):
                        raise ValueError(f"invalid public suffix {section} length")
                    for number, line in enumerate(data[pos:end].decode("utf-8").splitlines(), 1):
                        hits(line, "public-suffix-database", path, f"{section} line {number}", result)
                    pos = end
                if pos != len(data):
                    raise ValueError("unexpected public suffix database tail")
                counts["public_suffix_databases"] += 1
                continue
            with archive.open(entry) as stream:
                head = stream.read(1024)
                if head.startswith(b"\x03\x00\x08\x00"):
                    xml.append(path)
                    continue
                if path == "AndroidManifest.xml":
                    raise ValueError("manifest is not binary XML")
                encoding = looks_textual(head)
                if encoding is not None:
                    try:
                        value = (head + stream.read()).decode(encoding)
                        if any(ord(c) < 32 and c not in "\t\n\f\r" for c in value):
                            raise ValueError("embedded control bytes")
                    except (UnicodeError, ValueError):
                        encoding = None
                if encoding is None:
                    if Path(path).suffix.lower() in TEXT_SUFFIXES:
                        raise ValueError(f"declared text could not be decoded: {path}")
                    binary.append({"entry": path, "bytes": entry.file_size})
                else:
                    counts["plain_text_files"] += 1
                    for number, line in enumerate(value.splitlines(), 1):
                        hits(line, "plain-text", path, f"line {number}", result)

    def dump(task):
        mode, entry = task
        args = [aapt2, "dump", mode, str(apk)]
        if entry != "resources.arsc":
            args.extend(["--file", entry])
        output = subprocess.check_output(args, stderr=subprocess.PIPE).decode("utf-8")
        findings = []
        resource = ""
        for line_number, line in enumerate(output.splitlines(), 1):
            if mode == "resources" and line.lstrip().startswith("resource "):
                resource = line.strip().split(" ", 3)[0:3]
                resource = " ".join(resource) + ", "
            hits(line, f"aapt2-{mode}", entry, f"{resource}dump line {line_number}", findings)
        return findings

    tasks = [("strings", "resources.arsc"), ("resources", "resources.arsc")]
    for entry in xml:
        tasks.extend([("xmlstrings", entry), ("xmltree", entry)])
    with ThreadPoolExecutor(max_workers=jobs) as pool:
        for findings in pool.map(dump, tasks):
            result.extend(findings)
    if digest(apk) != checksum:
        raise ValueError("APK changed during the scan")
    counts.update(compiled_xml_files=len(xml), aapt2_dumps=len(tasks), binary_content_exclusions=len(binary))
    return {
        "apk": str(apk), "sha256": checksum, "bytes": apk.stat().st_size,
        "aapt2": aapt2, "aapt2_version": subprocess.check_output(
            [aapt2, "version"], stderr=subprocess.STDOUT).decode().strip(),
        "counts": counts, "candidate_counts": Counter(hit["category"] for hit in result),
        "matching_pattern": TERM.pattern,
        "compiled_xml_entries": xml, "candidates": result, "binary_content_exclusions": binary,
        "boundary": "DEX string_ids, compiled resource and XML pools/trees, ZIP paths, decodable text, "
                    "the public suffix database and the bundled models.dev gzip JSON are covered. "
                    "Opaque binary content is inventoried without OCR, ELF disassembly, "
                    "model decoding or recursive archive expansion.",
    }


def same_file(left, right):
    return left.resolve() == right.resolve() or (left.exists() and right.exists() and left.samefile(right))


def write_report(path, report):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(report, ensure_ascii=True, indent=2) + "\n", encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--report", type=Path, required=True)
    parser.add_argument("--aapt2", help="path to aapt2 from Android SDK Build Tools")
    parser.add_argument("--jobs", type=int, choices=range(1, 9), default=2)
    parser.add_argument("--strict", action="store_true", help="fail on a hit not covered by a reviewed exception")
    parser.add_argument("--allowlist", type=Path,
                        help=f"enable strict audit with a specific rule file (default: {DEFAULT_ALLOWLIST.name})")
    args = parser.parse_args()
    allowlist_path = args.allowlist or (DEFAULT_ALLOWLIST if args.strict else None)
    if same_file(args.report, args.apk):
        parser.error("the report must have a different path from the input APK")
    if allowlist_path is not None and same_file(args.report, allowlist_path):
        parser.error("the report must have a different path from the allowlist")
    phase = "allowlist" if allowlist_path is not None else "scan"
    report = {"apk": str(args.apk.resolve())}
    try:
        rules = load_allowlist(allowlist_path) if allowlist_path is not None else None
        phase = "scan"
        report = scan(args.apk.resolve(strict=True), find_aapt2(args.aapt2), args.jobs)
    except (OSError, ValueError, IndexError, RecursionError, struct.error, zipfile.BadZipFile,
            subprocess.CalledProcessError) as error:
        detail = str(error)
        if isinstance(error, subprocess.CalledProcessError) and error.stderr:
            detail += ": " + error.stderr.decode(errors="replace").strip()
        report["error"] = {"phase": phase, "message": detail}
        if allowlist_path is not None:
            report["audit"] = {"status": "error", "allowlist": str(allowlist_path.resolve())}
        write_report(args.report, report)
        parser.exit(1, f"APK brand {phase} failed: {detail}\nReport: {args.report}\n")
    unknown = audit(report, rules, allowlist_path.resolve()) if rules is not None else 0
    write_report(args.report, report)
    print(f"{report['sha256']}  {report['apk']}\n{len(report['candidates'])} candidates, "
          f"{report['counts']['compiled_xml_files']} compiled XML files.")
    if rules is not None:
        print(f"Brand audit {report['audit']['status']}: {report['audit']['approved_hits']} approved, "
              f"{unknown} unapproved.")
    print(f"Report: {args.report}")
    return 1 if unknown else 0


if __name__ == "__main__":
    raise SystemExit(main())
