"""Build a self-contained, privacy-reduced activity report from actual mission traces."""
import argparse
import json
from pathlib import Path
import agent
from memory import compact, recent, orders

def series(samples):
    a,b=samples[0],samples[-1]
    track=[]
    events=orders(samples)
    by_order={i['order']:i for i in events}
    for s in samples:
        d=s['decision']
        row=by_order.get(d.get('order'))
        if row and row['end']==s['tick'] and 'inventory' in s:
            row['bag']=compact(s['inventory'])
            row['hp']=s.get('hp')
            row['food']=s.get('food')
            row['clock']=s.get('clock')
            row['camp']=d.get('camp')
        p=s['pos']
        if not track or track[-1][1:]!=p:
            track.append([s['tick'],*p])
    if not track or track[-1][0]!=b['tick']:track.append([b['tick'],*b['pos']])
    return dict(points=track,orders=events,initial=compact(a.get('inventory',{})),bag=compact(b.get('inventory',{})),
        hp=min(r['hp'] for r in samples),food=min(r['food'] for r in samples),camp=b['decision'].get('camp'),
        start=a['clock'],end=b['clock'],meters=b['meters'],elapsed=b['elapsedMs'],ticks=b['tick'],
        time95=b.get('tickP95'),cpu95=b.get('cpuP95'),frame95=b.get('frameP95'),recoveries=b.get('recoveries'),
        jumps=b['jumps'],status=b['state'])

def report(folder:Path,out:Path,count=6):
    state=agent.read_state(folder)
    sessions=[series(s) for s in recent(folder,state,count)]
    if not sessions:raise ValueError("没有与当前存档匹配的协同记录")
    content=Path(__file__).with_name('mission.html').read_text(encoding="utf-8")
    safe=json.dumps(sessions,ensure_ascii=False,separators=(',',':')).replace('<',r'\u003c')
    out.write_text(content.replace('/*LOG*/[]',safe),encoding="utf-8")
    return [(r['start'],r['end'],len(r['orders']),r['status']) for r in sessions]

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('--folder',type=Path,default=agent.DEFAULT)
    p.add_argument('--out',type=Path,default=Path('MineAgent-session.html'))
    p.add_argument('--count',type=int,choices=range(1,13),default=6)
    args=p.parse_args()
    print(report(args.folder,args.out,args.count))
