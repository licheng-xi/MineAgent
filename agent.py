"""Small local controller. Run with Python 3.10+. No network or input simulation."""
from __future__ import annotations
import argparse
import json
import math
import os
from pathlib import Path
import secrets
import time
import uuid

DEFAULT = Path("E:/.minecraft/versions/26.3-Fabric 0.20.1/mineagent")
SIMPLE = ("survey","prepare","build","night","exit","return","pick","stonepick","furnace","bench","boards","sticks","hold","align")
COUNT = {"wood":12,"mine":16,"rest":120}
EXTRA = ("light","eat","seal","kiln","ironpick","charcoal","torches","iron")
FARM=("hoe","bread","seeds","sow","harvest")
SIMPLE += EXTRA+FARM[:2]
COUNT.update(seeds=24,sow=24,harvest=24,ore=16,coal=16)
SHAFT = ("stair","tunnel")
FACES = ("north","east","south","west")
COMMANDS = SIMPLE+tuple(COUNT)+SHAFT+("go","go3","base","stove","stop")

def read_state(folder: Path):
    status = folder / "status.json"
    try:
        s = json.loads(status.read_text(encoding="utf-8"))
        for key in ("run", "world"):
            if str(uuid.UUID(s[key])) != s[key]:
                raise ValueError("invalid identifier")
        return s
    except (OSError, ValueError, TypeError, KeyError) as exc:
        raise RuntimeError(f"未找到有效的游戏状态。{exc}") from exc

def history(folder: Path, state, n=10):
    world = str(uuid.UUID(state["world"]))
    path = folder / f"world-{world}.jsonl"
    if not path.is_file():
        return []
    with path.open("rb") as stream:
        stream.seek(max(0, stream.seek(0, 2) - 256 * 1024))
        lines = stream.readlines()
    result=[]
    for line in lines[-n:]:
        try:
            item=json.loads(line)
        except (ValueError,UnicodeDecodeError):
            continue
        if isinstance(item,dict) and item.get("world")==world:
            result.append(item)
    return result

def propose(folder: Path, state, op, x=0, z=0, y=None):
    if state["mode"] not in ("explore","mission") or state["state"]!="running" or abs(time.time()*1000-state["at"])>2600:
        raise RuntimeError("没有活动的协同任务，请先在游戏里按 End")
    mission=state["mode"]=="mission"
    if op not in (COMMANDS if mission else ("go","resume","stop")):
        raise ValueError("当前模式不接受该目标")
    if mission:
        active=state["decision"]["skill"]
        if active!="idle" and op not in ("stop","hold") and not (active=="go" and op=="go"):
            raise RuntimeError("当前目标尚未完成，可先执行 await 或 hold")
        if op in COUNT and (type(x)!=int or not 1<=x<=COUNT[op]):
            raise ValueError("数量或时长越界")
        if op in SHAFT and (type(x)!=int or type(z)!=int or not 1<=x<=6 or not 0<=z<=3):
            raise ValueError("每次开挖 1 至 6 格，方向只能选择东南西北")
        if op in ("coal","ore","go3","align") and state.get("protocol",1)<4:
            raise ValueError("定向采矿需要 0.2.3 或更新的模组")
        if op in FARM and state.get("protocol",1)<3:
            raise ValueError("农田任务需要 0.2.2 或更新的模组")
        if op in SHAFT+EXTRA+("stove",) and state.get("protocol",1)<2:
            raise ValueError("请先在游戏里加载 0.2.1 或更新的模组")
    if op=="go3" and (type(y)!=int or abs(y-state["pos"][1])>64):
        raise ValueError("目标高度差不能超过 64 格")
    if op in ("go","go3","base","stove"):
        px,_,pz=state["pos"]
        if not all(type(i)==int for i in (x,z)) or math.hypot(x+.5-px,z+.5-pz)>(140 if op in ("go","go3") else 4):
            raise ValueError("坐标越界，导航最多 140 格，重新关联营地最多 4 格")
    req=dict(run=state["run"],world=state["world"],op=op,x=x,z=z,id=secrets.token_hex(8))
    if op=="go3":req.update(y=y)
    if mission:req.update(at=int(time.time()*1000),after=state["ack"])
    tmp=folder / ("request-"+req["id"]+".tmp")
    with tmp.open("x",encoding="utf-8") as out:
        json.dump(req,out,separators=(",",":"))
    os.replace(tmp,folder/"request.json")
    return req["id"]

def observe(folder: Path, state, seconds, seek=None):
    until=time.monotonic()+seconds
    while time.monotonic()<until:
        new=read_state(folder)
        if new["run"]!=state["run"]:
            raise RuntimeError("本轮已结束，拒绝将命令发给下一轮")
        if (seek is not None and new.get("ack")==seek) or (seek is None and new["state"]!="running"):
            return new
        if new["state"]!="running":
            raise RuntimeError("本轮已结束，指令未确认")
        time.sleep(.12)
    raise RuntimeError("等待确认超时，未重复发送")

def settle(folder, state, seconds):
    end=time.monotonic()+max(1,min(seconds,1550))
    while time.monotonic()<end:
        data=read_state(folder)
        if data["run"]!=state["run"] or data.get("ack")!=state.get("ack"):
            raise RuntimeError("任务发生变化，停止等待原指令")
        if data["state"]!="running" or not data.get("decision",{}).get("busy",True):return data
        if time.time()*1000-data["at"]>4000:raise RuntimeError("没有新的游戏反馈")
        time.sleep(.16)
    return data

def brief(data):
    d=data.get("decision",{})
    keys=("state","action","tick","clock","pos","hp","food","threat","inventory","goal")
    small={k:data[k] for k in keys if k in data and data[k] is not None}
    small.update({k:d[k] for k in ("result","order","camp","wall","enclosed","clockDelta","crops","farm") if k in d})
    return small

def main():
    p=argparse.ArgumentParser(description="MineAgent 本机观测与导航")
    p.add_argument("--folder",type=Path,default=DEFAULT)
    p.add_argument("--brief",action="store_true")
    p.add_argument("--until",type=int,default=0,help="确认后最多等待若干秒查看结果")
    subs=p.add_subparsers(required=True,dest="action")
    for op in ("state","history","context","resume","stop",*SIMPLE):
        subs.add_parser(op)
    for op in ("go","go3","base","stove"):
        move=subs.add_parser(op)
        move.add_argument("x",type=int)
        if op=="go3":move.add_argument("y",type=int)
        move.add_argument("z",type=int)
    for op in COUNT:
        subs.add_parser(op).add_argument("x",type=int)
    for op in SHAFT:
        dig=subs.add_parser(op)
        dig.add_argument("face",choices=FACES)
        dig.add_argument("x",type=int)
    for op in ("wait","await"):
        subs.add_parser(op).add_argument("--seconds",type=int,default=70)
    args=p.parse_args()
    try:
        data=read_state(args.folder)
        if args.action=="context":
            from memory import context
            print(json.dumps(context(args.folder,data),ensure_ascii=False,indent=None if args.brief else 2))
            return
        if args.action=="history":
            data=history(args.folder,data)
        elif args.action=="await":
            data=settle(args.folder,data,args.seconds)
        elif args.action=="wait":
            data=observe(args.folder,data,min(max(args.seconds,1),1300))
        elif args.action!="state":
            z=FACES.index(args.face) if args.action in SHAFT else getattr(args,"z",0)
            ident=propose(args.folder,data,args.action,getattr(args,"x",0),z,getattr(args,"y",None))
            data=observe(args.folder,data,3,ident)
            if args.until>0:data=settle(args.folder,data,args.until)
        if args.brief:data=[brief(s) for s in data] if isinstance(data,list) else brief(data)
        print(json.dumps(data,ensure_ascii=False,indent=None if args.brief else 2))
    except (OSError,RuntimeError,ValueError,KeyError) as exc:
        p.error(str(exc))

if __name__=="__main__":
    main()
