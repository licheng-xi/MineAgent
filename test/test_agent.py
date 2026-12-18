import json
import sys
import tempfile
import time
import unittest
import uuid
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
import agent

class Protocol(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.root=Path(self.tmp.name)
        self.state=dict(mode="explore",state="running",world=str(uuid.uuid4()),run=str(uuid.uuid4()),
                        at=int(time.time()*1000),pos=[-62,66,81],ack="")
        self.write()
    def tearDown(self):
        self.tmp.cleanup()
    def write(self):
        (self.root/"status.json").write_text(json.dumps(self.state))
    def test_target(self):
        req=agent.propose(self.root,agent.read_state(self.root),"go",0,4)
        sent=json.loads((self.root/"request.json").read_text())
        self.assertEqual(sent["id"],req)
        self.assertEqual(sent["world"],self.state["world"])
        self.assertEqual(sent["run"],self.state["run"])
        self.state["ack"]=req
        self.write()
        self.assertEqual(agent.observe(self.root,self.state,.1,req)["ack"],req)
    def test_guards(self):
        for change in (dict(state="interrupted"),dict(at=0),dict(mode="opening")):
            with self.assertRaises(RuntimeError):agent.propose(self.root,self.state|change,"resume")
        for op in (("go",5000,12),("go",True,4),("go",.5,0),("arbitrary",0,0)):
            with self.assertRaises(ValueError):agent.propose(self.root,self.state,*op)
        self.assertFalse((self.root/"request.json").exists())
    def test_world_switch(self):
        stale=self.state.copy()
        self.state["run"]=str(uuid.uuid4());self.write()
        with self.assertRaises(RuntimeError):agent.observe(self.root,stale,.2)
        self.state["world"]="../other";self.write()
        with self.assertRaises(RuntimeError):agent.read_state(self.root)
    def test_history(self):
        log=self.root/("world-"+self.state["world"]+".jsonl")
        log.write_text(json.dumps(self.state)+"\n"+json.dumps(self.state|dict(world="another"))+"\n{")
        self.assertEqual(agent.history(self.root,self.state),[self.state])
    def test_finished(self):
        self.state["state"]="explored";self.write()
        self.assertEqual(agent.observe(self.root,self.state,.1)["state"],"explored")
        with self.assertRaises(RuntimeError):agent.observe(self.root,self.state,.1,"unknown")
    def test_mission(self):
        state=self.state|dict(mode="mission",protocol=4,decision={"skill":"idle","busy":False},ack="1234567890abcdef")
        for op in agent.COMMANDS:
            x,z=(-62,81) if op in ("go","go3","base","stove") else (1,0)
            request=agent.propose(self.root,state,op,x,z,66 if op=="go3" else None)
            sent=json.loads((self.root/"request.json").read_text())
            self.assertEqual((sent["op"],sent["id"],sent["after"]),(op,request,state["ack"]))
            self.assertLess(abs(sent["at"]-time.time()*1000),1500)
        with self.assertRaises(ValueError):agent.propose(self.root,state,"mine",17)
        with self.assertRaises(ValueError):agent.propose(self.root,state,"base",1,10)
        with self.assertRaises(RuntimeError):agent.propose(self.root,state|dict(at=1),"prepare")
        with self.assertRaises(RuntimeError):agent.propose(self.root,state|dict(decision=dict(skill="build")),"wood",1)
        self.state=state;self.write()
        self.assertEqual(agent.settle(self.root,state,1)["ack"],state["ack"])
        with self.assertRaises(RuntimeError):agent.settle(self.root,state|dict(ack="stale"),1)
if __name__=="__main__":unittest.main()
