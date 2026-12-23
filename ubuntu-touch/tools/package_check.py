#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses the core of an unpacked package as the window would, inside its confinement when one is named.

    tools/package_check.py <package folder> [--profile NAME] [--model FILE.gguf]

It makes a task, runs a command in the terminal, starts a project, and with --model gets an answer from
that model in llama.cpp. Every step says what happened; the first that fails ends it.
"""
import argparse, json, os, pathlib, queue, shutil, subprocess, sys, threading, time

ap = argparse.ArgumentParser()
ap.add_argument("package", type=pathlib.Path)
ap.add_argument("--profile")
ap.add_argument("--model", type=pathlib.Path)
ap.add_argument("--name", default="fonebrew.asystemofcells")
o = ap.parse_args()
core = o.package / "core"
data, cache = (pathlib.Path.home() / p / o.name for p in (".local/share", ".cache"))
for d in (data, cache):
    shutil.rmtree(d, ignore_errors=True)
    d.mkdir(parents=True)
(cache / "tmp").mkdir()

cpu = pathlib.Path("/proc/cpuinfo").read_text()
kinds = [k for k, need in (("i8mm", " i8mm"), ("dot", " asimddp"), ("avx2", " avx2"), ("plain", "")) if need in cpu and (core / "model" / k).is_dir()]
# The same way of starting it as app/src/main.cpp.
start = [str(core / "jre/bin/java"), "-XX:+UseSerialGC", "-XX:MaxRAMPercentage=20", "-XX:-UsePerfData", "-XX:-UseContainerSupport",
         f"-XX:SharedArchiveFile={core}/fonebrew.jsa", "-Xlog:disable", "-Xlog:all=error:stderr", "-XX:+DisplayVMOutputToStderr", f"-XX:ErrorFile={cache}/java-fault.log",
         "-Djava.awt.headless=true", f"-Djava.io.tmpdir={cache}/tmp", f"-Djava.library.path={core}/model/{kinds[0]}",
         "-cp", str(core / "jars/fonebrew-core.jar"), "dev.fonebrew.ubuntu.MainKt", str(data), str(cache)]
if o.profile:
    start = ["aa-exec", "-p", o.profile, "--"] + start
began = time.time()
p = subprocess.Popen(start, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, env={**os.environ, "FONEBREW_TOOLS": str(core / "tools"), "PATH": f"{core}/tools:{os.environ['PATH']}"})
heard, states, pieces, n = queue.Queue(), {}, {}, 0


def listen():
    for line in p.stdout:
        heard.put(json.loads(line))
    heard.put(None)


threading.Thread(target=listen, daemon=True).start()


def until(what, has, seconds=60):
    end = time.time() + seconds
    while not has():
        try:
            m = heard.get(timeout=max(0.01, end - time.time()))
        except queue.Empty:
            sys.exit(f"FAILED waiting for {what}. States: {json.dumps(states)[:3000]}\n{faults()}")
        if m is None:
            sys.exit(f"FAILED: the core stopped with {p.wait()} while waiting for {what}\n{faults()}")
        if "hello" in m: states["hello"] = m
        elif "id" in m: states[f"answer {m['id']}"] = m
        elif "piece" in m: pieces[m["key"]] = pieces.get(m["key"], "") + m["piece"].get("text", "")
        else: states[m["key"]] = m["state"]


def faults():
    f = cache / "faults.log"
    return f.read_text()[-4000:] if f.exists() else "no faults written down"


def ask(op, **args):
    global n
    n += 1
    me = n
    p.stdin.write(json.dumps({"id": me, "op": op, "args": args}) + "\n"); p.stdin.flush()
    until(op, lambda: f"answer {me}" in states)
    a = states.pop(f"answer {me}")
    if not a["ok"]:
        sys.exit(f"FAILED {op}: {a.get('say')}\n{faults()}")
    return a["result"]


def watch(topic, **args):
    p.stdin.write(json.dumps({"op": "watch", "key": topic, "topic": topic, "args": args}) + "\n"); p.stdin.flush()
    until(topic, lambda: topic in states)


def ok(what): print(f"ok  {time.time() - began:5.1f}s  {what}", flush=True)


until("hello", lambda: "hello" in states)
ok(f"it says hello, version {states['hello']['version']}, model library for: {kinds[0]}")
if o.profile:
    said = subprocess.run(["ps", "-eo", "label:80,args"], capture_output=True, text=True).stdout
    line = next((l for l in said.splitlines() if "MainKt" in l and "aa-exec" not in l), "")
    if "(enforce)" not in line: sys.exit(f"FAILED: it isn't confined: {line}")
    ok("it is confined, and the confinement is enforced")
watch("todo"); ask("todo.add", title="Try it on a phone")
until("the task", lambda: "Try it on a phone" in json.dumps(states["todo"]))
ok("a task is kept")
watch("terminal"); ask("terminal.run", line="echo one two | wc -w; which grep; echo the-end-$((40+2))")
until("the terminal", lambda: states["terminal"].get("turn", 0) > 0 and "the-end-42" in pieces.get("terminal", "") + states["terminal"].get("text", ""))
said = pieces.get("terminal", "") + states["terminal"].get("text", "")
if o.profile and "/core/tools/grep" not in said: sys.exit(f"FAILED: the terminal used other tools: {said}")
ok("the terminal runs the package's own tools")
ask("terminal.run", line="sh -c 'sleep 60; echo late'")
until("it at work", lambda: states["terminal"].get("running"))
ask("terminal.stop")
until("the stop", lambda: not states["terminal"].get("running"), 10)
ok("what runs in the terminal can be stopped")
ask("git.who", name="A Person", email="person@example.org")
project = ask("projects.new", name="first")["id"]
ask("project.make", id=project, path="notes.txt")
ask("project.commit", id=project, message="Notes")
ok("a project is started and committed to")
if o.model:
    # Files reach the app through the data folder, as the phone's file picker hands them over.
    given = data / "given"; given.mkdir(); shutil.copy(o.model, given / o.model.name)
    ask("models.import", path=str(given / o.model.name))
    watch("models")
    until("the model in the list", lambda: any("stories" in json.dumps(r) for g in states["models"].values() if isinstance(g, list) for r in g))
    which = next(r for g in states["models"].values() if isinstance(g, list) for r in g if "stories" in json.dumps(r))
    ask("models.use", id=which["id"])
    watch("chat"); ask("chat.send", text="Once upon a time")
    until("an answer", lambda: not states["chat"].get("writing") and any(s.get("who") == "model" and s.get("text") for s in states["chat"].get("steps", [])), 120)
    ok("the model answers: " + next(s["text"] for s in states["chat"]["steps"] if s.get("who") == "model")[:80].replace("\n", " "))
rss = int(next(l for l in open(f"/proc/{p.pid}/status") if l.startswith("VmRSS")).split()[1]) // 1024
p.stdin.close()
code = p.wait(30)
if code: sys.exit(f"FAILED: it ended with {code}")
ok(f"it stops when the window goes. It was using {rss} MB")
f = cache / "faults.log"
if f.exists(): sys.exit("FAILED: faults were written down\n" + f.read_text()[-4000:])
