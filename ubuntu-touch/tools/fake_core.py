#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""A stand-in for Fonebrew's core, for looking at and testing the window without a phone or a model.

It answers with the messages in ../protocol/examples/<scene>.json, which the real core's tests check
their own shapes against, so the two can't drift apart. FAKE_SCENE picks the scene; FAKE_LOG writes down
every message the window sent, one JSON object a line.
"""
import json, os, sys, threading, time

here = os.path.dirname(os.path.abspath(__file__))
examples = os.path.join(here, "..", "protocol", "examples")


def load(scene):
    with open(os.path.join(examples, scene + ".json"), encoding="utf-8") as f:
        return json.load(f)


world = load("everything")
for extra in filter(None, os.environ.get("FAKE_SCENE", "").split(",")):
    more = load(extra)
    world["topics"].update(more.get("topics", {}))
    world["answers"].update(more.get("answers", {}))

out = threading.Lock()
log = open(os.environ["FAKE_LOG"], "a", encoding="utf-8") if os.environ.get("FAKE_LOG") else None
watched = {}


def say(message):
    with out:
        sys.stdout.write(json.dumps(message, ensure_ascii=False) + "\n")
        sys.stdout.flush()


def tell(topic):
    for key, name in list(watched.items()):
        if name == topic:
            say({"key": key, "state": world["topics"].get(topic)})


def write_an_answer(text):
    chat = world["topics"]["chat"]
    chat["steps"] = chat["steps"] + [{"id": "u%d" % len(chat["steps"]), "who": "you", "text": text}]
    chat.update(writing=True, needsModel=False)
    tell("chat")
    keys = [k for k, t in watched.items() if t == "chat"]
    for k in keys:
        say({"key": k, "piece": {"start": True}})
    for word in "Here is what I would do first, and why.".split(" "):
        time.sleep(0.04)
        for k in keys:
            say({"key": k, "piece": {"text": word + " "}})
    chat["steps"] = chat["steps"] + [{"id": "m%d" % len(chat["steps"]), "who": "model", "by": "Medium", "text": "Here is what I would do first, and why.",
                                      "blocks": [{"k": "p", "h": "Here is what I would do first, and why."}]}]
    chat["writing"] = False
    tell("chat")


say({"hello": "fonebrew", "version": "0.0-fake"})
for line in sys.stdin:
    m = json.loads(line)
    if log:
        log.write(json.dumps(m, ensure_ascii=False) + "\n")
        log.flush()
    op = m.get("op")
    if op == "watch":
        watched[m["key"]] = m["topic"]
        say({"key": m["key"], "state": world["topics"].get(m["topic"])})
    elif op == "unwatch":
        watched.pop(m["key"], None)
    else:
        a = world["answers"].get(op, {"ok": True, "result": {}})
        say(dict(a, id=m["id"]))
        if op == "chat.send":
            threading.Thread(target=write_an_answer, args=(m["args"]["text"],), daemon=True).start()
