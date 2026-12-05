#!/usr/bin/env python3
"""Install or remove the Rime processor without replacing user YAML."""

import argparse
import hashlib
import os
import re
import stat
import sys
import tempfile
from pathlib import Path

PROCESSOR_KEY = "engine/processors/@before 0"
PROCESSOR = "lua_processor@*ime_caret"
LEGACY = {
    PROCESSOR_KEY: "lua_processor@*ime_state",
    "engine/filters/@before 0": "lua_filter@*ime_state",
}
PATCH_HEADER = re.compile(r"""^(?:patch|"patch"|'patch')[ \t]*:[ \t]*(?P<empty>\{\}[ \t]*)?(?P<comment>#[^\r\n]*)?$""")
PATCH_ENTRY = re.compile(r"""(?:"([^"]+)"|'([^']+)'|([^:]+?))[ \t]*:[ \t]*(.*)""")
SCHEMA_NAME = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.-]*")
SHIPPED_REPORTERS = {
    "b9ad54b46f842e0489630bd229efe056c9c2959164766b682dc15ca4a8299f37",  # 1.1.0
}


def _entry(line):
    match = PATCH_ENTRY.fullmatch(line)
    if not match:
        return None, None
    key = next(value for value in match.groups()[:3] if value is not None)
    raw = match[4]
    values = [PROCESSOR, *LEGACY.values()]
    for value in values:
        scalar = rf"""(?:{re.escape(value)}|"{re.escape(value)}"|'{re.escape(value)}')"""
        if re.fullmatch(scalar + r"(?:[ \t]+#.*|[ \t]*)", raw):
            return key, value
    return key, None


def update_config(text, install):
    """Edit only direct entries of the standard Rime patch mapping."""
    newline = "\r\n" if "\r\n" in text else "\n"
    lines = text.splitlines(keepends=True)
    headers = [
        index for index, line in enumerate(lines)
        if re.match(r"""^(?:patch|"patch"|'patch')[ \t]*:""", line)
    ]
    documents = [index for index, line in enumerate(lines) if line.rstrip() == "---"]
    top_level = [line.rstrip() for line in lines if line and not line[0].isspace()
                 and not line.startswith(("#", "%")) and line.rstrip() != "---"]
    if (len(headers) > 1 or len(documents) > 1
            or any(not re.match(r"""^(?:"[^"]+"|'[^']+'|[\w./-]+)[ 	]*:""", line) for line in top_level)):
        raise ValueError("Expected a single block-style Rime YAML mapping.")
    line_to_add = f'"{PROCESSOR_KEY}": "{PROCESSOR}"'
    if not headers:
        if not install:
            return text
        if text and not text.endswith(("\r", "\n")):
            text += newline
        return text + f"patch:{newline}  {line_to_add}{newline}"

    index = headers[0]
    header = PATCH_HEADER.fullmatch(lines[index].rstrip("\r\n"))
    if not header:
        raise ValueError("Expected a block-style patch mapping or patch: {}.")
    end = index + 1
    meaningful = []
    while end < len(lines):
        line = lines[end].rstrip("\r\n")
        if line.strip() and not line.lstrip().startswith("#"):
            if not line.startswith((" ", "\t")):
                break
            if line.startswith("\t"):
                raise ValueError("Tab-indented YAML requires a manual merge.")
            meaningful.append((end, len(line) - len(line.lstrip(" "))))
        end += 1

    if header["empty"] and meaningful:
        raise ValueError("Unexpected indented content after patch: {}.")
    indent = min((width for _, width in meaningful), default=2)
    remove = set()
    installed = False
    for pos, width in meaningful:
        if width != indent:
            continue
        key, value = _entry(lines[pos][width:].rstrip("\r\n"))
        if key is None:
            raise ValueError("Unexpected patch entry. Merge the processor manually.")
        if key == PROCESSOR_KEY and value == PROCESSOR and install and not installed:
            installed = True
        elif (key == PROCESSOR_KEY and value == PROCESSOR) or (
            key in LEGACY and value == LEGACY[key]
        ):
            remove.add(pos)
        elif key == PROCESSOR_KEY and install:
            raise ValueError(f"Existing {PROCESSOR_KEY} entry. Add {PROCESSOR} manually before ascii_composer.")

    if install and not installed:
        if header["empty"]:
            lines[index] = lines[index][:header.start("empty")] + (header["comment"] or "") + newline
        elif not lines[index].endswith(("\r", "\n")):
            lines[index] += newline
        lines.insert(index + 1, " " * indent + line_to_add + newline)
        remove = {pos + 1 for pos in remove}
    elif remove and all(pos in remove for pos, _ in meaningful):
        colon = lines[index].index(":")
        comment = header["comment"]
        ending = newline if lines[index].endswith(("\r", "\n")) else ""
        lines[index] = lines[index][:colon + 1] + " {}" + (" " + comment if comment else "") + ending

    return "".join(line for pos, line in enumerate(lines) if pos not in remove)


def write_atomic(path, data):
    mode = stat.S_IMODE(path.stat().st_mode) if path.exists() else 0o600
    with tempfile.NamedTemporaryFile(dir=path.parent, prefix=".ime-caret-", delete=False) as handle:
        temp = Path(handle.name)
        try:
            handle.write(data)
            handle.flush()
            handle.close()
            temp.chmod(mode)
            os.replace(temp, path)
        finally:
            temp.unlink(missing_ok=True)


def default_dir():
    if sys.platform == "win32" and os.environ.get("APPDATA"):
        return Path(os.environ["APPDATA"]) / "Rime"
    if sys.platform == "darwin":
        return Path.home() / "Library" / "Rime"
    return None


def read_optional(path):
    try:
        return path.read_bytes()
    except FileNotFoundError:
        return None


def configure(directory, schema, install):
    if not directory.is_dir():
        raise ValueError(f"Rime user directory not found: {directory}")
    if not SCHEMA_NAME.fullmatch(schema):
        raise ValueError("Expected a Rime schema ID, such as rime_ice.")
    if not (directory / f"{schema}.schema.yaml").is_file() and not (
        directory / "build" / f"{schema}.schema.yaml"
    ).is_file():
        if install:
            print(f"Check that {schema} is an installed Rime schema.", file=sys.stderr)

    custom = directory / f"{schema}.custom.yaml"
    raw = read_optional(custom)
    text = (raw or b"").decode("utf-8-sig")
    patched = update_config(text, install)
    reporter = directory / "lua" / "ime_caret.lua"
    bundled = (Path(__file__).parent / "lua" / reporter.name).read_bytes()
    installed = read_optional(reporter)
    digest = hashlib.sha256(installed.replace(b"\r\n", b"\n")).hexdigest() if installed is not None else None
    owned = installed == bundled or digest in SHIPPED_REPORTERS
    if install and installed is not None and not owned:
        raise ValueError(f"Existing Lua file differs: {reporter} (SHA-256 {digest}).")

    if install and installed != bundled:
        reporter.parent.mkdir(exist_ok=True)
        if read_optional(reporter) != installed:
            raise ValueError(f"Lua reporter changed while processing: {reporter}. Run the command again.")
        write_atomic(reporter, bundled)

    if patched != text:
        if read_optional(custom) != raw:
            raise ValueError(f"Configuration changed while processing: {custom}. Run the command again.")
        if raw:
            backup = custom.with_name(custom.name + ".ime-caret.bak")
            try:
                with backup.open("xb") as handle:
                    handle.write(raw)
            except FileExistsError:
                pass
        encoding = "utf-8-sig" if raw and raw.startswith(b"\xef\xbb\xbf") else "utf-8"
        write_atomic(custom, patched.encode(encoding))

    if not install:
        configs = directory.glob("*.yaml")
        if not any(b"lua_processor@*ime_caret" in config.read_bytes() for config in configs):
            if owned and read_optional(reporter) == installed:
                reporter.unlink()
            elif installed is not None:
                print(f"Kept modified Lua file: {reporter}", file=sys.stderr)
            for name in ("ime-caret.state", "ime-caret.state.tmp"):
                (directory / name).unlink(missing_ok=True)

    print(f"Updated {schema} in {directory}. Redeploy Rime using its menu.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("install", "uninstall"))
    parser.add_argument("--rime-dir", type=Path, default=default_dir())
    parser.add_argument("--schema", default="rime_ice")
    args = parser.parse_args()
    if args.rime_dir is None:
        parser.error("Provide --rime-dir for this platform.")
    try:
        configure(args.rime_dir, args.schema, args.action == "install")
    except (OSError, ValueError) as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
