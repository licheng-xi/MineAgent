"""Generate an offline track report. Coordinates are relative to each run, names and identifiers omitted."""
import json
from pathlib import Path
from agent import DEFAULT
labels={"hundred":"百格跑图","explore":"自主探索","opening":"采木与合成","day":"生存测试"}
def read(file):
    rows=[json.loads(line) for line in file.read_text(encoding="utf8").splitlines() if line.strip()]
    if not rows or rows[-1]["state"]=="running":return None
    st=rows[-1]
    title=labels.get(st["mode"],"实测")
    if st["action"]=="waypoint":title="途中改道"
    x,y,z=rows[0]["pos"]
    points=[[r["elapsedMs"]/1000,round(r["pos"][0]-x,2),round(r["pos"][2]-z,2),r["pos"][1],
             r["meters"],r["jumps"],r["recoveries"],r["pauses"],r["action"]] for r in rows]
    return dict(label=title,points=points,info={k:st.get(k) for k in
      ["action","state","elapsedMs","hp","food","jumps","net","meters","pauses","maxIdleTicks","recoveries","frameP95","tickP95","cpuP95"]})
def write(files,dest):
    data=[item for item in map(read,files) if item]
    page=Path(__file__).with_name("report.html").read_text(encoding="utf8")
    dest.write_text(page.replace("/*TRACKS*/[]",json.dumps(data,separators=(",",":")).replace("<","\\u003c")),encoding="utf8")
if __name__=="__main__":
    write(sorted(DEFAULT.glob("run-*.jsonl")),Path("MineAgent-report.html"))
