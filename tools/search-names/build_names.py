#!/usr/bin/env python3
"""Makes assets/search_names.txt: how people type the names of chains, and the name the maps have.

usage: build_names.py <nsi.min.json> <out.txt>

The input is dist/nsi.min.json of the name-suggestion-index (BSD 3-Clause, see the notice in the output). Each line
of the output is "typed<TAB>name", both as words() leaves them; it must do what SearchWords.words() does in the app.
Two kinds of line: a nickname or short name ("secu"), and a name of several words run together ("chickfila").
A typed form that is itself the name of something, or that stands for two different names, is left out.
"""
import json, re, sys, unicodedata

KEEP = re.compile(r"^(brands)/(amenity|shop|leisure|tourism|office|healthcare|craft)/")


def words(text):
    flat = "".join(c for c in unicodedata.normalize("NFD", text or "") if not unicodedata.combining(c)).lower()
    return [w for w in re.split("[^a-z0-9]+", re.sub("['\u2019`]", "", flat)) if w]


def latin(text):
    return bool(text) and all(ord(c) < 0x250 or ord(c) in (0x2019,) for c in text)


LICENCE = """## BSD 3-Clause

Copyright 2026, name-suggestion-index contributors

Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided with the distribution.

3. Neither the name of the copyright holder nor the names of its contributors may be used to endorse or promote products derived from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE."""


def main(source, out):
    nsi = json.load(open(source))
    names, forms = set(), {}
    places = [i for path, group in nsi["nsi"].items() if KEEP.match(path) for i in group["items"]]
    for item in places:
        tags = item["tags"]
        for key in ("name", "brand", "operator"):
            if latin(tags.get(key)):
                names.add(" ".join(words(tags[key])))
    for item in places:
        tags = item["tags"]
        name = next((tags[k] for k in ("name", "brand", "operator") if latin(tags.get(k))), None)
        if not name:
            continue
        own = words(name)
        full = " ".join(own)
        also = [a for k in ("short_name", "alt_name", "official_name") for a in tags.get(k, "").split(";")]
        also += item.get("matchNames", [])
        typed = {" ".join(words(a)) for a in also if latin(a)}
        typed |= {t.replace(" ", "") for t in typed}
        if 2 <= len(own) <= 4:
            typed.add("".join(own))
        for t in typed:
            # An official name that only adds words to the name leads nowhere new.
            if len(t) >= 3 and t != full and t not in names and not (set(own) <= set(t.split())):
                forms.setdefault(t, set()).add(full)
    lines = sorted(f"{t}\t{n}" for t, (n, *more) in ((t, sorted(ns)) for t, ns in forms.items()) if not more)
    names = sorted(n for n in names if len(n) >= (6 if " " in n else 4) and not n.isdigit())
    meta = nsi["_meta"]
    with open(out, "w") as f:
        f.write(f"# From the name-suggestion-index {meta['version']}, https://github.com/osmlab/name-suggestion-index\n"
                "# Made by tools/search-names/build_names.py\n#\n")
        f.write("".join(f"# {line}".rstrip() + "\n" for line in LICENCE.splitlines()))
        f.write("\n".join(lines) + "\n")
        f.write("\n".join(n + "\t" for n in names) + "\n")
    print(len(places), "entries,", len(lines), "typed forms,", len(names), "names")


if __name__ == "__main__":
    main(*sys.argv[1:])
