#!/usr/bin/env python3
"""Copy the developer guide's Java samples into tf-corra-docs.

    scripts/export-doc-snippets.py ../tf-corra-docs/content/snippets/java

Java samples live in services/*/src/test/java/co/timefiber/corra/examples/ (and mcp/src/test/java/... for the
corra-mcp add-on) between
"// snippet-start:<name>" and "// snippet-end:<name>"; every one runs against a mock server (WireMock)
in `./gradlew test`. docs-snippets/ holds the samples that
are not Java (install, logging). Every file is written as <name>.<ext>; the docs build renders the
Jinja placeholders ({{ sdk.group_id }} ...).
"""
import pathlib
import re
import shutil
import sys
import textwrap

ROOT = pathlib.Path(__file__).resolve().parent.parent
START = re.compile(r"^\s*// snippet-start:([a-z0-9-]+)\s*$")
END = re.compile(r"^\s*// snippet-end:([a-z0-9-]+)\s*$")


def extract():
    found = {}
    files = list(ROOT.glob("services/*/src/test/java/co/timefiber/corra/examples/*.java"))
    files += list(ROOT.glob("mcp/src/test/java/co/timefiber/corra/examples/*.java"))
    for f in sorted(files):
        name, buf = None, []
        for line in f.read_text().splitlines():
            m = START.match(line)
            if m:
                name, buf = m.group(1), []
                continue
            m = END.match(line)
            if m:
                if m.group(1) != name:
                    sys.exit(f"{f}: snippet-end:{m.group(1)} closes {name}")
                if name in found:
                    sys.exit(f"{f}: snippet {name} defined twice")
                found[name] = textwrap.dedent("\n".join(buf)).strip("\n") + "\n"
                name = None
                continue
            if name:
                buf.append(line)
        if name:
            sys.exit(f"{f}: snippet {name} not closed")
    return found


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    dest = pathlib.Path(sys.argv[1])
    if not dest.is_dir():
        sys.exit(f"{dest} is not a directory")
    snippets = extract()
    for name, text in snippets.items():
        for old in dest.glob(name + ".*"):
            old.unlink()
        (dest / f"{name}.java").write_text(text)
    for f in sorted((ROOT / "docs-snippets").iterdir()):
        for old in dest.glob(f.stem + ".*"):
            old.unlink()
        shutil.copy(f, dest / f.name)
    print(f"{len(snippets)} Java samples + {len(list((ROOT / 'docs-snippets').iterdir()))} other files -> {dest}")


if __name__ == "__main__":
    main()
