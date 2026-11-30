#!/usr/bin/env python3
"""Moves Java classes to new packages for the Spring Modulith migration (docs/modulith-migration.md, Phase 1).

Usage: python3 scripts/modulith/move_classes.py <moves-file>   (run from the repository root)

The moves file has one move per line, `old.fully.Qualified.Name -> new.fully.Qualified.Name`; blank lines and lines
starting with `#` are ignored. Main and test classes are listed the same way.

What it does, and only this (a pure move, no logic change):
  1. `git mv` every file and rewrite its `package` line;
  2. replace every occurrence of an old fully qualified name in src/ (Java, YAML, properties, XML), which also covers
     fully qualified names inside JPQL strings and `kafka.yml`;
  3. add an explicit import where a class used a moved class without an import (same package or a wildcard import
     of the old package), and where a moved class used a class of its old package without an import.
Compile and run the tests afterwards; package-private access across the new boundary shows up as compile errors.
"""
import os
import re
import subprocess
import sys

SRC_ROOTS = ["src/main/java", "src/test/java"]
TEXT_SUFFIXES = (".java", ".yml", ".yaml", ".properties", ".xml")


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def write(path, text):
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


def strip_comments_and_strings(text):
    text = re.sub(r"/\*.*?\*/", " ", text, flags=re.S)
    text = re.sub(r"//[^\n]*", " ", text)
    text = re.sub(r'"""(?:.|\n)*?"""', '""', text)
    return re.sub(r'"(?:\\.|[^"\\])*"', '""', text)


def package_of(fqn):
    return fqn.rsplit(".", 1)[0]


def simple_of(fqn):
    return fqn.rsplit(".", 1)[1]


def find_source(fqn):
    rel = fqn.replace(".", "/") + ".java"
    for root in SRC_ROOTS:
        path = os.path.join(root, rel)
        if os.path.exists(path):
            return root, path
    sys.exit(f"source not found for {fqn}")


def all_java_files():
    for root in SRC_ROOTS:
        for dirpath, _, files in os.walk(root):
            for name in files:
                if name.endswith(".java"):
                    yield os.path.join(dirpath, name)


def fqn_of(path):
    text = read(path)
    match = re.search(r"^\s*package\s+([\w.]+)\s*;", text, re.M)
    return f"{match.group(1)}.{os.path.basename(path)[:-5]}" if match else None


def add_import(text, fqn):
    simple = simple_of(fqn)
    if re.search(rf"^import\s+{re.escape(fqn)}\s*;", text, re.M):
        return text
    if re.search(rf"^import\s+[\w.]+\.{simple}\s*;", text, re.M):
        return text  # another class with the same simple name is imported; leave it to the compiler to flag
    line = f"import {fqn};\n"
    imports = list(re.finditer(r"^import\s+(?!static)[\w.]+(?:\.\*)?\s*;\n", text, re.M))
    if imports:
        pos = imports[0].start()
    else:
        pkg = re.search(r"^\s*package\s+[\w.]+\s*;\n", text, re.M)
        pos = pkg.end()
        line = "\n" + line
    return text[:pos] + line + text[pos:]


def main():
    moves = {}
    for raw in read(sys.argv[1]).splitlines():
        raw = raw.strip()
        if not raw or raw.startswith("#"):
            continue
        old, new = [part.strip() for part in raw.split("->")]
        moves[old] = new

    # state before the move: every class, its package and simple name
    before = {}
    for path in all_java_files():
        fqn = fqn_of(path)
        if fqn:
            before[fqn] = path

    # 1. move the files and rewrite their package
    for old, new in moves.items():
        root, path = find_source(old)
        target = os.path.join(root, new.replace(".", "/") + ".java")
        os.makedirs(os.path.dirname(target), exist_ok=True)
        subprocess.run(["git", "mv", path, target], check=True)
        text = read(target)
        text = re.sub(r"^(\s*package\s+)[\w.]+(\s*;)", rf"\g<1>{package_of(new)}\g<2>", text, count=1, flags=re.M)
        write(target, text)

    final = {}  # class fqn after the move -> path
    for path in all_java_files():
        fqn = fqn_of(path)
        if fqn:
            final[fqn] = path
    old_to_final = {fqn: moves.get(fqn, fqn) for fqn in before}

    # 2. replace fully qualified names everywhere (longest first, never a prefix of a longer name)
    pattern_pairs = [(re.compile(re.escape(old) + r"(?![\w])"), new)
                     for old, new in sorted(moves.items(), key=lambda kv: -len(kv[0]))]
    for root in ["src"]:
        for dirpath, _, files in os.walk(root):
            for name in files:
                if not name.endswith(TEXT_SUFFIXES):
                    continue
                path = os.path.join(dirpath, name)
                text = read(path)
                changed = text
                for pattern, new in pattern_pairs:
                    changed = pattern.sub(new, changed)
                if changed != text:
                    write(path, changed)

    # 3. imports that used to be implicit (same package or wildcard import of the old package)
    for old_fqn, final_fqn in old_to_final.items():
        path = final[final_fqn]
        text = read(path)
        code = strip_comments_and_strings(text)
        old_pkg, new_pkg = package_of(old_fqn), package_of(final_fqn)
        wildcards = set(re.findall(r"^import\s+([\w.]+)\.\*\s*;", text, re.M))
        visible_old_pkgs = {old_pkg} | wildcards
        updated = text
        for other_old, other_final in old_to_final.items():
            if other_old == old_fqn or package_of(other_final) == new_pkg:
                continue
            if package_of(other_old) not in visible_old_pkgs:
                continue
            # it was visible without an explicit import before; is it still?
            if old_fqn not in moves and other_old not in moves:
                continue
            if re.search(rf"(?<![\w.]){simple_of(other_old)}\b", code):
                updated = add_import(updated, other_final)
        if updated != text:
            write(path, updated)

    print(f"moved {len(moves)} classes")


if __name__ == "__main__":
    main()
