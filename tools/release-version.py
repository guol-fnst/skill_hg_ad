#!/usr/bin/env python3
"""Choose an increasing public release version without modifying the checkout."""
import argparse
import pathlib
import re


def parse(value):
    if not re.fullmatch(r"v?(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)", value):
        raise ValueError("Invalid release version")
    result = tuple(map(int, value.removeprefix("v").split(".")))
    major, minor, patch = result
    if minor >= 100 or patch >= 10000 or major * 1000000 + minor * 10000 + patch > 2100000000:
        raise ValueError("Version exceeds Android versionCode range; bump the minor/major version")
    return result


def choose(base, latest):
    version = parse(base)
    if latest:
        previous = parse(latest)
        if version <= previous:
            version = parse("%d.%d.%d" % (previous[0], previous[1], previous[2] + 1))
    major, minor, patch = version
    return ".".join(map(str, version)), major * 1000000 + minor * 10000 + patch


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--latest", default="")
    args = parser.parse_args()
    source = pathlib.Path(__file__).resolve().parent.parent / "version.properties"
    base = next(line.split("=", 1)[1].strip() for line in source.read_text().splitlines() if line.startswith("versionName="))
    version, code = choose(base, args.latest)
    print(f"version={version}\nversion_code={code}")
