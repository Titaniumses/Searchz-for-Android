#!/usr/bin/env python3
"""Generate Searchz's offline network-filter assets from their pinned sources."""

import argparse
import re
from pathlib import Path
from urllib.request import urlopen


REVISION = "35e2a0a2a4d7059f9f1b90505510c2df5e9af93c"
ADAWAY_REVISION = "40757f166b5d1534e67400b5b93f5c822ae84319"
BLOCK_LISTS = (
    "easylist/easylist_adservers.txt",
    "easyprivacy/easyprivacy_trackingservers.txt",
    "easyprivacy/easyprivacy_trackingservers_general.txt",
    "easyprivacy/easyprivacy_trackingservers_international.txt",
    "easyprivacy/easyprivacy_trackingservers_thirdparty.txt",
)
PATH_LISTS = ("easylist/easylist_specific_block.txt", "easyprivacy/easyprivacy_specific.txt")
ALLOW_LISTS = (
    "easylist/easylist_allowlist.txt",
    "easyprivacy/easyprivacy_allowlist.txt",
    "easyprivacy/easyprivacy_allowlist_international.txt",
)
LABEL = r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"
HOST = rf"({LABEL}(?:\.{LABEL})+)"
BLOCK = re.compile(rf"\|\|{HOST}\^", re.ASCII | re.IGNORECASE)
PATH_BLOCK = re.compile(rf"\|\|{HOST}(/[a-z0-9./_%~-]+)(\^?)", re.ASCII | re.IGNORECASE)
ALLOW = re.compile(rf"@@(?:\|\||\|?https?://){HOST}(?=[\^/:?$|]|$)", re.ASCII | re.IGNORECASE)
DOMAIN = re.compile(HOST, re.ASCII | re.IGNORECASE)
ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"


def download(url):
    with urlopen(url, timeout=30) as response:
        return response.read().decode("utf-8-sig")


def filter_lines(revision, path):
    url = f"https://raw.githubusercontent.com/easylist/easylist/{revision}/{path}"
    conditional_depth = 0
    for line in download(url).splitlines():
        line = line.strip()
        if line.startswith("!#if "):
            conditional_depth += 1
        elif line == "!#endif":
            conditional_depth -= 1
        elif conditional_depth == 0 and line and not line.startswith("!"):
            yield line
        if conditional_depth < 0:
            raise ValueError(f"Unmatched !#endif in {path}")
    if conditional_depth:
        raise ValueError(f"Unclosed !#if in {path}")


def easylist_data(revision):
    paths = (*BLOCK_LISTS, *PATH_LISTS, *ALLOW_LISTS)
    sources = {path: list(filter_lines(revision, path)) for path in paths}
    blocked = {
        match[1].lower()
        for path in BLOCK_LISTS
        for line in sources[path]
        if (match := BLOCK.fullmatch(line))
    }
    blocked_paths = {
        (match[1].lower(), match[2].lower() + match[3])
        for path in (*BLOCK_LISTS, *PATH_LISTS)
        for line in sources[path]
        if (match := PATH_BLOCK.fullmatch(line))
    }
    allow_rules = [line for rules in sources.values() for line in rules if line.startswith("@@")]
    allowed = {match[1].lower() for line in allow_rules if (match := BLOCK.fullmatch(line[2:]))}
    # For new rules, also keep a destination available when an upstream exception
    # requires page or request conditions that this matcher cannot determine.
    guarded = {
        match[1].lower()
        for line in allow_rules
        if (match := ALLOW.match(line))
    } - allowed
    if not blocked or not guarded or not blocked_paths:
        raise ValueError("An upstream filter set was empty")
    header = [
        "! EasyList and EasyPrivacy domain data",
        "! Source: The EasyList authors (https://easylist.to/)",
        f"! Upstream: https://github.com/easylist/easylist/tree/{revision}",
        "! License for this data: CC BY-SA 3.0 Unported",
        "! https://creativecommons.org/licenses/by-sa/3.0/",
        "! https://easylist.to/pages/licence.html",
        "! Adapted: unconditional domain and literal path rules, host exceptions (@), and scoped destination guards (~).",
        *[f"! Referenced source file: {path}" for path in paths],
    ]
    output = [*header, *sorted(blocked - allowed), *(f"@{host}" for host in sorted(allowed)),
              *(f"~{host}" for host in sorted(guarded)),
              *(f"{host}{path}" for host, path in sorted(blocked_paths) if host not in allowed)]
    print(f"EasyList/EasyPrivacy: {len(blocked - allowed)} domains, {len(blocked_paths)} paths, "
          f"{len(allowed)} exceptions and {len(guarded)} destination guards")
    return output


def adaway_data():
    base = f"https://github.com/AdAway/adaway.github.io/blob/{ADAWAY_REVISION}/hosts.txt"
    source = f"https://raw.githubusercontent.com/AdAway/adaway.github.io/{ADAWAY_REVISION}/hosts.txt"
    hosts = set()
    for line in download(source).splitlines():
        mapping = line.partition("#")[0].split()
        if mapping and mapping[0] in ("127.0.0.1", "0.0.0.0"):
            hosts.update(host.lower() for host in mapping[1:] if DOMAIN.fullmatch(host))
    if not hosts:
        raise ValueError("The AdAway hosts list was empty")
    print(f"AdAway: {len(hosts)} exact hostnames")
    return [
        "! AdAway hosts data by Kicelo, Dominik Schuermann and AdAway contributors",
        f"! Source: {base}",
        "! https://adaway.org/hosts.txt",
        "! License for this data: CC BY 3.0 Unported (https://creativecommons.org/licenses/by/3.0/)",
        "! Adapted: extracted, normalized and de-duplicated hostnames; applied to exact hosts only.",
        *sorted(hosts),
    ]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--revision", default=REVISION, help="Full EasyList Git commit hash")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-f0-9]{40}", args.revision):
        parser.error("--revision must be a full Git commit hash")
    rules, adaway = easylist_data(args.revision), adaway_data()
    (ASSETS / "content-filters.txt").write_text("\n".join(rules) + "\n", encoding="utf-8")
    (ASSETS / "adaway-hosts.txt").write_text("\n".join(adaway) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
