"""One bounded set of model choices. Validates the whole set before the first action.
No shell, no timer service, and no new action after a failed postcondition."""
from __future__ import annotations
from dataclasses import dataclass
import argparse
import math
import json
import time
import agent

OUTCOMES={
    "go3":"arrived","align":"aligned","survey":"surveyed","go":"arrived","return":"arrived","base":"linked","stove":"linked",
    "prepare":"tool_ready","build":"sheltered","seal":"sheltered","exit":"outside",
    "ore":"ore_gathered","coal":"ore_gathered","wood":"wood_collected","mine":"stone_gathered","stair":"excavated","tunnel":"excavated",
    "kiln":"kiln_ready","charcoal":"smelted","iron":"smelted","light":"illuminated","eat":"fed",
    "seeds":"seeds_collected","sow":"sown","harvest":"harvested",
    **dict.fromkeys(("boards","sticks","bench","pick","stonepick","ironpick","furnace","torches","hoe","bread"),"done")
}
PRODUCTS={
    "pick":"wooden_pickaxe","stonepick":"stone_pickaxe","ironpick":"iron_pickaxe","bench":"crafting_table",
    "torches":"torch","hoe":"wooden_hoe","bread":"bread","charcoal":"charcoal","iron":"iron_ingot",
    "ore":"raw_iron","coal":"coal","sticks":"stick","furnace":"furnace","mine":"cobblestone","seeds":"wheat_seeds","harvest":"wheat"
}

@dataclass(frozen=True)
class Goal:
    op:str
    x:int=0
    z:int=0
    y:int|None=None

def parse(line:str):
    if len(line)>480 or len(line.split("/"))>8:raise ValueError("一次最多八个目标")
    goals=[]
    for raw in line.split("/"):
        parts=raw.split()
        if not parts or parts[0] not in OUTCOMES:raise ValueError("不支持的目标")
        op,*args=parts
        if op=="go3" and len(args)==3:
            x,y,z=map(int,args)
            if max(abs(x),abs(z))>30000000 or not -64<=y<=320:raise ValueError("坐标超出边界")
            target=Goal(op,x,z,y)
        elif op in ("go","base","stove") and len(args)==2:
            x,z=map(int,args)
            if max(abs(x),abs(z))>30000000:raise ValueError("坐标超出边界")
            target=Goal(op,x,z)
        elif op in agent.SHAFT and len(args)==2:
            direction,n=args
            if direction not in agent.FACES or not 1<=int(n)<=6:raise ValueError("开挖方向或数量无效")
            target=Goal(op,int(n),agent.FACES.index(direction))
        elif op in agent.COUNT and len(args)==1:
            if not 1<=int(args[0])<=agent.COUNT[op]:raise ValueError("数量超出边界")
            target=Goal(op,int(args[0]))
        elif not args and op not in ("go","go3","base","stove",*agent.COUNT,*agent.SHAFT):
            target=Goal(op)
        else:raise ValueError("参数数量不匹配")
        goals.append(target)
    return goals

def amount(s,name):
    return s.get("inventory",{}).get("minecraft:"+name,0)

def changed(before,after,suffix):
    def total(s):
        return sum(n for k,n in s.get("inventory",{}).items() if k.endswith(suffix))
    return total(after)-total(before)

def check(g,before,after,ident):
    op=g.op
    d=after.get("decision",{})
    if before["run"]!=after["run"] or after["world"]!=before["world"] or after.get("ack")!=ident:
        return "session_changed"
    if after.get("state")!="running":return after.get("state","stopped")
    if d.get("busy"):return "in_progress"
    if after["hp"]<before["hp"]:return "health_dropped"
    if d.get("order")!=before["decision"]["order"]+1 or d.get("last")!=op:return "unexpected_transition"
    if d.get("result")!=OUTCOMES[op]:return d.get("result","unconfirmed")
    if op in PRODUCTS:
        item=PRODUCTS[op]
        if amount(after,item)-amount(before,item)<max(1,g.x):return "missing_product"
    if op=="go3" and abs(after["pos"][1]-g.y)>.12:return "wrong_height"
    if op in ("go","go3") and math.hypot(after["pos"][0]-g.x-.5,after["pos"][2]-g.z-.5)>1.25:return "off_target"
    if op in ("build","seal") and not d.get("enclosed"):return "open_shelter"
    if op=="exit" and (d.get("enclosed") or not d.get("opened")):return "still_inside"
    if op=="base" and (not d.get("table") or not d.get("camp")):return "unverified_site"
    if op in ("kiln","stove") and not d.get("kiln"):return "unverified_kiln"
    if op=="light" and amount(before,"torch")-amount(after,"torch")!=1:return "torch_count"
    if op=="eat" and after["food"]<=before["food"]:return "no_food_change"
    if op=="wood" and changed(before,after,"_log")<g.x:return "missing_logs"
    if op=="boards" and changed(before,after,"_planks")<1:return "missing_planks"
    if op=="sow" and amount(before,"wheat_seeds")-amount(after,"wheat_seeds")<g.x:return "seed_count"
    if op in agent.SHAFT and d.get("stairs",{}).get("steps")!=g.x:return "unfinished_path"
    return None

def live(s,root):
    return s.get("mode")=="mission" and s.get("state")=="running" and s.get("run")==root.get("run") and \
           s.get("world")==root.get("world") and not s.get("decision",{}).get("busy",True) and \
           abs(time.time()*1000-s["at"])<=2600

def execute(folder,goals,seconds=90):
    root=agent.read_state(folder)
    if not live(root,root):raise RuntimeError("没有空闲的协同会话")
    if root.get("protocol",1)<4 and any(g.op in ("ore","coal","align","go3") for g in goals):raise ValueError("定向采矿需要 0.2.3 或更新的模组")
    if root.get("protocol",1)<3 and any(g.op in agent.FARM for g in goals):raise ValueError("农田任务需要 0.2.2 或更新的模组")
    if root.get("protocol",1)<2 and any(g.op in agent.EXTRA+agent.SHAFT+("stove",) for g in goals):
        raise ValueError("任务需要 0.2.1 或更新的模组")
    end=time.monotonic()+max(1,min(seconds,240))
    current=root
    completed=[]
    reason=None
    for g in goals:
        before=agent.read_state(folder)
        if not live(before,root) or before["ack"]!=current["ack"] or before["decision"]["order"]!=current["decision"]["order"]:
            reason="state_changed";break
        if before.get("threat") or before["hp"]<root["hp"]:
            reason="risk";break
        if before.get("clock",0)%24000>=11800 and g.op in ("prepare","stair","tunnel","mine","seeds","wood"):
            reason="late";break
        if time.monotonic()>=end:reason="budget";break
        try:
            ticket=agent.propose(folder,before,g.op,g.x,g.z,g.y)
            ack=agent.observe(folder,before,3,ticket)
            current=agent.settle(folder,ack,max(1,end-time.monotonic()))
            reason=check(g,before,current,ticket)
        except (OSError,ValueError,RuntimeError) as err:
            reason=str(err);break
        if reason:break
        completed.append(g.op)
    return dict(completed=completed,remaining=[g.op for g in goals[len(completed):]],reason=reason,
                latest=agent.brief(agent.read_state(folder)))

def main():
    p=argparse.ArgumentParser(description="下发一组模型目标，逐个验收，异常时停止后续目标")
    p.add_argument("goals",help='用 / 分开，例如 "go 89 380 / base 87 379 / bread / eat"')
    p.add_argument("--folder",type=agent.Path,default=agent.DEFAULT)
    p.add_argument("--seconds",type=int,default=90)
    args=p.parse_args()
    try:
        result=execute(args.folder,parse(args.goals),args.seconds)
    except (OSError,ValueError,RuntimeError,KeyError) as exc:
        p.error(str(exc))
    print(json.dumps(result,ensure_ascii=False,separators=(",",":")))
    return 2 if result["reason"] else 0

if __name__=="__main__":raise SystemExit(main())
