import json
import pathlib
import sys
import tempfile
import time
import unittest
import uuid

sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]))
import agent
import memory
import mission_report

class JournalCase(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.folder=pathlib.Path(self.temp.name)
        self.now=int(time.time()*1000)
        self.base=dict(at=self.now,run=str(uuid.uuid4()),world=str(uuid.uuid4()),mode='mission',protocol=2,
                       state='running',instance=self.now-500,ack="",clock=23000,tick=10,food=15,hp=20,
                       pos=[-5,64,3],decision=dict(skill="idle",order=0,busy=False,result="ready"),
                       inventory={"minecraft:stick":2},meters=0,elapsedMs=500,jumps=0,threat=[])
        self.write()
    def write(self):
        (self.folder/'status.json').write_text(json.dumps(self.base),encoding='utf8')
    def tearDown(self):
        self.temp.cleanup()
    def save(self,n,*records):
        (self.folder/f'run-{n}.jsonl').write_text('\n'.join(map(json.dumps,records))+'\n{"broken":',encoding="utf8")
    def test_timeline(self):
        move=self.base|dict(decision=dict(order=1,skill='go',busy=True,result='running'))
        done=move|dict(decision=dict(order=1,skill='idle',busy=False,result='arrived',last='go'),tick=20,clock=23010)
        self.save(4,self.base,move,done,done|dict(tick=50))
        data=next(memory.recent(self.folder,done))
        actions=memory.orders(data)
        self.assertEqual(len(actions),1)
        self.assertEqual((actions[0]['end'],actions[0]['result']),(20,'arrived'))
    def test_rewind(self):
        self.save(1,self.base)
        self.save(2,self.base|dict(clock=24500))
        self.assertEqual(list(memory.recent(self.folder,self.base)),[])
    def test_cross_world(self):
        for n,change in enumerate((dict(world='elsewhere'),dict(instance=23),dict(at=self.now+50),dict(mode='day'))):
            self.save(n,self.base|change)
        self.assertEqual(list(memory.recent(self.folder,self.base)),[])
        legacy=self.base.copy()
        del legacy['instance']
        self.assertTrue(memory.same_world(legacy,self.base))
        self.assertFalse(memory.same_world(legacy|dict(at=self.now-501),self.base))
    def test_camp_is_only_a_hint(self):
        marker={'x':5,'y':72,'z':3}
        d=self.base['decision']|dict(camp=marker,table=True)
        self.save(2,self.base|dict(decision=d))
        result=memory.context(self.folder,self.base)
        self.assertEqual(result['checkCamp'],marker)
        self.assertNotIn('camp',result)
        self.assertFalse((self.folder/'request.json').exists())
        self.assertFalse(memory.context(self.folder,self.base|dict(at=self.now-50000))['live'])
    def test_guards(self):
        for n,face in ((0,0),(-1,0),(8,2),(3,7),(4,True),(1.0,2)):
            with self.assertRaises(ValueError):agent.propose(self.folder,self.base,'stair',n,face)
        for op in agent.EXTRA+agent.SHAFT:
            with self.assertRaises(ValueError):agent.propose(self.folder,self.base|dict(protocol=1),op,1,1)
        self.assertFalse((self.folder/'request.json').exists())
        agent.propose(self.folder,self.base,'tunnel',6,3)
        sent=json.loads((self.folder/'request.json').read_text())
        self.assertEqual((sent['x'],sent['z']),(6,3))
    def test_report_escapes_metadata(self):
        self.save(1,self.base|dict(inventory={'minecraft:</script><script>evil':5}))
        path=self.folder/'trace.html'
        mission_report.report(self.folder,path)
        page=path.read_text(encoding='utf8')
        for sensitive in ('</script><script>evil',self.base['world'],self.base['run'],'/*LOG*/[]'):
            self.assertNotIn(sensitive,page)
        self.assertIn(r'\u003c/script>',page)

if __name__=='__main__':unittest.main()
