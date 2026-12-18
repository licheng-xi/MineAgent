"""Read-only, world-scoped summaries for a high-level player. No command replay."""
from __future__ import annotations
import json
import time
from pathlib import Path

def rows(path:Path):
    """The game can still be appending the last line."""
    with path.open("rb") as stream:
        for raw in stream:
            if len(raw)>131072:continue
            try:
                event=json.loads(raw)
            except (ValueError,UnicodeDecodeError):
                continue
            if isinstance(event,dict) and isinstance(event.get("decision"),dict):
                yield event

def same_world(sample,state):
    if sample.get("world")!=state.get("world") or sample.get("mode")!="mission":return False
    # An older journal without an instance token is an observation only.
    tag=state.get("instance")
    if tag and "instance" not in sample:
        return sample.get("at",0)>=tag
    return not tag or sample.get("instance")==tag

def recent(folder,state,count=6):
    """Latest first. A clock rewind or a new copy of the save starts a new timeline."""
    seen=0
    cutoff=state.get("clock")
    for path in sorted(folder.glob("run-[0-9]*.jsonl"),reverse=True)[:64]:
        seq=rows(path)
        first=next(seq,None)
        if not first or not same_world(first,state) or first.get("at",0)>state["at"]:continue
        samples=[first]
        for s in seq:
            if s.get("run")==first["run"] and s.get("at",0)<=state["at"] and same_world(s,state):
                samples.append(s)
        if cutoff is not None and samples[-1].get("clock",0)>cutoff+3:break
        cutoff=first.get("clock")
        yield samples
        seen+=1
        if seen==count:break

def compact(bag):
    return {name.removeprefix("minecraft:"):n for name,n in bag.items() if n}

def orders(samples):
    """Count a result once, independent of the time spent waiting for a new decision."""
    actions=[]
    previous=None
    for s in samples:
        d=s["decision"]
        if not d.get("order"):continue
        if previous!=d["order"]:
            if actions and actions[-1]["result"]=="running":actions[-1]["result"]="interrupted"
            actions.append(dict(order=d["order"],skill=d["skill"] if d.get("busy") else d.get("last"),
                                start=s["tick"],end=s["tick"],result="running",pos=s["pos"]))
            previous=d["order"]
        a=actions[-1]
        if a["result"]!="running":continue
        a["end"]=s["tick"]
        a["pos"]=s["pos"]
        if not d.get("busy"):
            a["result"]=d["result"]
        elif s.get("state")!="running":
            a["result"]=s["state"]
    return actions

def context(folder:Path,state):
    """Evidence for the next choice. This cannot enqueue an action or resume a task."""
    d=state.get("decision",{})
    clock=state.get("clock",0)
    age=round(time.time()-state["at"]/1000,1)
    live=state.get("state")=="running" and 0<=age<=2.6 and state.get("mode")=="mission"
    out=dict(live=live,ageSeconds=age,clock=clock,daytime=clock%24000,
             pos=state["pos"],hp=state.get("hp"),food=state.get("food"),threat=state.get("threat",[]),
             inventory=compact(state.get("inventory",{})),skill=d.get("skill"),result=d.get("result"))
    if state.get("durability"):out["bestDurability"]=compact(state["durability"])
    if d.get("camp") and d.get("table"):out["camp"]=d["camp"]
    out["enclosed"]=d.get("enclosed",False)
    if d.get("crops"):out["crops"]=d["crops"]
    if d.get("kiln"):out["kiln"]=d["kiln"]
    if d.get("stairs"):out["stairs"]=d["stairs"]
    out["seen"]=[[b["type"],b["x"],b["y"],b["z"],state["tick"]-b["tick"]] for b in d.get("observed",[])
                 if 0<=state["tick"]-b["tick"]<=600]
    decisions=[]
    longest=0
    recorded=0
    marks={}
    for seq in recent(folder,state,10):
        end=seq[-1]
        longest=max(longest,end["decision"].get("clockDelta",0))
        recorded+=end.get("elapsedMs",0)
        for item in reversed(orders(seq)):
            if len(decisions)<8:
                decisions.append([item["skill"],item["result"],item["pos"]])
        for event in reversed(seq):
            v=event["decision"]
            if v.get("crops") and "crops" not in out and "checkField" not in out:
                out["checkField"]=v["crops"].get("anchor")
            for b in v.get("observed",[]):
                name=b["type"]
                if name not in marks and name in ("lava","iron","coal","melon","hay"):
                    marks[name]=[b["x"],b["y"],b["z"]]
            if v.get("camp") and v.get("table") and "camp" not in out and "checkCamp" not in out:
                out["checkCamp"]=v["camp"]
            if v.get("kiln") and "kiln" not in out and "checkKiln" not in out:
                out["checkKiln"]=v["kiln"]
    out["recent"]=decisions[::-1]
    out["longestSessionTicks"]=longest
    out["recentMinutes"]=round(recorded/60000,1)
    if marks:out["pastSightings"]=marks
    return out
