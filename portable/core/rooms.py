#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes the tables for data/dao and data/entity, which Room writes on Android. Usage: rooms.py OUT.kt

Reads each entity's fields and each DAO's annotations out of the app's own source, so a new column or question
needs nothing here. A question it can't put into Kotlin stops the build."""
import os, re, sys

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
DATA = os.path.join(REPO, "core-engine/src/main/java/dev/fonebrew/data")

def clean(t): return re.sub(r"(?m)^\s*//.*$", "", re.sub(r"/\*.*?\*/", "", t, flags=re.S))
def read(d): return [(f, clean(open(os.path.join(DATA, d, f), encoding="utf-8").read())) for f in sorted(os.listdir(os.path.join(DATA, d))) if f.endswith(".kt")]

ents, imports = {}, set()
for f, t in read("entity"):
    imports |= set(re.findall(r"(?m)^import (dev\.fonebrew\S+)$", t))
    m = re.search(r"data class (\w+)\((.*?)\n\)", t, re.S)
    table = re.search(r'tableName = "(\w+)"', t).group(1)
    keys = re.search(r"primaryKeys = \[([^\]]*)\]", t)
    fields = []; auto = None; key = re.findall(r'"(\w+)"', keys.group(1)) if keys else []
    for line in m.group(2).split("\n"):
        g = re.match(r"\s*(@PrimaryKey(\(autoGenerate = true\))?)?\s*val (\w+): ([\w<>?.]+)", line)
        if not g:
            if line.strip(): sys.exit(f"{f}: can't read the field in: {line.strip()}")
            continue
        fields.append((g.group(3), g.group(4)))
        if g.group(1): key.append(g.group(3)); auto = g.group(3) if g.group(2) else None
    ents[m.group(1)] = dict(table=table, fields=fields, key=key, auto=auto)
by_table = {e["table"]: n for n, e in ents.items()}

def writer(n, ty):
    base = ty.rstrip("?"); q = "?" if ty.endswith("?") else ""
    v = f"e.{n}"
    if base in ("String", "Int", "Boolean", "Long", "Double"): return v
    if base == "List<String>": return f"{v}{q}.let {{ JSONArray(it) }}" if q else f"JSONArray({v})"
    if base == "ByteArray": return f"java.util.Base64.getEncoder().encodeToString({v})"
    return f"{v}{q}.name"
def reader(n, ty):
    base = ty.rstrip("?"); null = ty.endswith("?")
    g = {"String": f'o.getString("{n}")', "Int": f'o.getInt("{n}")', "Boolean": f'o.getBoolean("{n}")', "Long": f'o.getLong("{n}")', "Double": f'o.getDouble("{n}")',
         "List<String>": f'o.getJSONArray("{n}").let {{ a -> List(a.length()) {{ i -> a.getString(i) }} }}', "ByteArray": f'java.util.Base64.getDecoder().decode(o.getString("{n}"))'}.get(base, f'{base}.valueOf(o.getString("{n}"))')
    return f'if (o.isNull("{n}")) null else {g}' if null else g

def where(s, params, f):
    s = s.strip(); out = []
    for tok in re.findall(r"\(|\)|\bAND\b|\bOR\b|\w+\s*(?:>=|<=|=|>|<)\s*:\w+|\S+", s):
        g = re.match(r"(\w+)\s*(>=|<=|=|>|<)\s*:(\w+)$", tok)
        if g and g.group(3) in params: out.append(f"it.{g.group(1)} {'==' if g.group(2) == '=' else g.group(2)} {g.group(3)}")
        elif tok in ("(", ")"): out.append(tok)
        elif tok in ("AND", "OR"): out.append({"AND": "&&", "OR": "||"}[tok])
        else: sys.exit(f"{f}: can't put this condition into Kotlin: {s}")
    return " ".join(out)

def order(s, f):
    parts = []
    for c in s.split(","):
        g = re.match(r"(\w+)(?: (ASC|DESC))?$", c.strip())
        if not g: sys.exit(f"{f}: can't put this order into Kotlin: {s}")
        parts.append((g.group(1), g.group(2) == "DESC"))
    a, d = parts[0]; out = f"compareBy{'Descending' if d else ''}<E> {{ it.{a} }}"
    for a, d in parts[1:]: out += f".thenBy{'Descending' if d else ''} {{ it.{a} }}"
    return out

PATH = """val by = t.rows.associateBy { it.id }; val out = ArrayList<MessageNodeEntity>(); var at = by[leafId]
        while (at != null && out.size <= by.size) { out += at; at = at.parentId?.let(by::get) }
        return out"""

daos, used = [], []
for f, t in read("dao"):
    name = re.search(r"interface (\w+)", t).group(1); body = t[t.index("{", t.index("interface")) + 1:]
    out = []; table = None
    for g in re.finditer(r'@(Insert(?:\([^)]*\))?|Update|Delete|Query\(\s*(?:"""(.*?)"""|"([^"]*)")\s*,?\s*\)|Transaction)\s*(suspend )?fun (\w+)\(([^)]*)\)(?:: ([^\n=]+))?', body, re.S):
        what, q3, q1, sus, fn, args, ret = g.groups(); ps = [a.split(":")[0].strip() for a in args.split(",") if a.strip()]
        sig = f"    override {sus or ''}fun {fn}({args.strip()}){': ' + ret.strip() if ret else ''}"
        if what == "Transaction": continue
        if what.startswith(("Insert", "Update", "Delete")):
            table = table or ents[args.split(":")[1].strip()]["table"]
            op = "update" if what == "Update" else "delete" if what == "Delete" else "insert"
            out.append(f"{sig} {{ t.{op}({ps[0]}{', ' + str('REPLACE' in what).lower() if op == 'insert' else ''}) }}"); continue
        q = " ".join((q3 or q1).split())
        if q.startswith("WITH RECURSIVE ancestors"): out.append(f"{sig} {{\n        {PATH}\n    }}"); continue
        m = re.match(r"SELECT (\*|\w+|MAX\(\w+\)|COUNT\(\*\)) FROM (\w+)(?: WHERE (.*?))?(?: ORDER BY (.*?))?(?: LIMIT (:?\w+))?$", q)
        if not m: sys.exit(f"{f}: can't put this question into Kotlin: {q}")
        sel, tb, wh, od, lim = m.groups(); table = tb; e = by_table[tb]
        expr = "rows"
        if wh: expr += f".filter {{ {where(wh, ps, f)} }}"
        if od: expr += f".sortedWith({order(od, f).replace('<E>', f'<{e}>')})"
        if lim: expr += f".take({lim.lstrip(':')})"
        flow = ret.strip().startswith("Flow<"); inner = ret.strip()[5:-1] if flow else ret.strip()
        if sel == "*": expr += ".toList()" if inner.startswith("List<") else ".firstOrNull()"
        elif sel.startswith("MAX"): expr += f".maxOfOrNull {{ it.{sel[4:-1]} }}"
        elif sel.startswith("COUNT"): expr += ".size" if "." in expr else ".size"
        else: expr += f".map {{ it.{sel} }}"
        out.append(f"{sig} = " + (f"t.watch {{ rows -> {expr} }}" if flow else expr.replace("rows", "t.rows", 1)))
    want = len(re.findall(r"(?m)^\s*(?:suspend )?fun \w+", body)) - len(re.findall("@Transaction", body))
    if want != len(out): sys.exit(f"{f}: {want} functions, {len(out)} understood")
    daos.append(f"private class {name}Here(private val t: Table<{by_table[table]}>) : {name} {{\n" + "\n".join(out) + "\n}"); used.append((name, table))

L = ["// Written by portable/core/rooms.py. Don't edit.", "package dev.fonebrew.data", "", "import dev.fonebrew.data.dao.*", "import dev.fonebrew.data.entity.*", "import dev.fonebrew.portable.RowForm", "import dev.fonebrew.portable.Table",
     "import java.io.File", "import kotlinx.coroutines.flow.Flow", "import org.json.JSONArray", "import org.json.JSONObject"] + [f"import {i}" for i in sorted(imports)] + [""]
for n, e in ents.items():
    key = " + \"\\u0000\" + ".join(f"it.{k}" + ("" if ty == "String" else ".toString()") for k in e["key"] for x, ty in e["fields"] if x == k)
    L += [f"private val {n}Form = RowForm<{n}>(", f"    \"{e['table']}\", {{ {key} }},", "    { e -> JSONObject()" + "".join(f'.put("{x}", {writer(x, ty)})' for x, ty in e["fields"]) + " },",
          f"    {{ o -> {n}(" + ", ".join(f"{x} = {reader(x, ty)}" for x, ty in e["fields"]) + ") }," + (f" {{ e, n -> e.copy({e['auto']} = n) }}," if e["auto"] else ""), ")", ""]
L += daos + ["", "/** Every table, in one folder. */", "class AppDatabase(dir: File) {"]
L += [f"    private val {e['table']} by lazy {{ Table(File(dir, \"{e['table']}.jsonl\"), {n}Form) }}" for n, e in ents.items()]
app = clean(open(os.path.join(DATA, "AppDatabase.kt"), encoding="utf-8").read()); by = dict(used)
for fn, d in re.findall(r"abstract fun (\w+)\(\): (?:[\w.]+\.)?(\w+)", app): L.append(f"    private val _{fn} by lazy {{ {d}Here({by[d]}) }}\n    fun {fn}(): {d} = _{fn}")
L += ["}", ""]
text = "\n".join(L); os.makedirs(os.path.dirname(os.path.abspath(sys.argv[1])), exist_ok=True)
if not os.path.exists(sys.argv[1]) or open(sys.argv[1], encoding="utf-8").read() != text: open(sys.argv[1], "w", encoding="utf-8").write(text)
print(f"{len(ents)} tables, {len(daos)} DAOs")
