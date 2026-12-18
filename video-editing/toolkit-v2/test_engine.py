import tempfile,unittest
from pathlib import Path
from engine import render,run,stream,tempo,compensation
class Test(unittest.TestCase):
 def setUp(self):
  self.tmp=tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup); self.d=Path(self.tmp.name); self.p=self.d/'source.mp4'
  run('-f','lavfi','-i','testsrc2=size=160x120:rate=24','-f','lavfi','-i','sine=frequency=440:sample_rate=48000','-t','3','-c:v','libx264','-c:a','aac',self.p)
 def plan(self,**kw):
  return dict({'confirmed':True,'video':[{'file':str(self.p)}],'audio':[],'height':720,'width':960,'output_dir':str(self.d)},**kw)
 def test_render(self):
  plan=self.plan(video=[{'file':str(self.p),'start':0,'end':1,'speed':2,'reverse':True},{'file':str(self.p),'start':1,'end':2,'speed':.5,'crop':[0,0,120,100]}],audio=[{'file':str(self.p),'end':1,'speed':.8,'reverse':True,'offset':.1,'fade_out':.1},{'file':str(self.p),'end':1,'volume':.2}],style='retro',dehaze=True)
  r=render(plan); self.assertLessEqual(r['delta_seconds'],.025); self.assertEqual(stream(r['output'],'video')['height'],720)
  self.assertTrue(Path(r['output']).name.startswith('source_')); print('mix:',r['delta_seconds'])
 def test_tail_copy(self):
  plan={'confirmed':True,'video':[{'file':str(self.p)}],'audio':[{'file':str(self.p)}],'copy_video':True,'output_dir':str(self.d),'tail':{'seconds':1,'speed':1.6,'crossfade':.03},'allow_end_trim':True}
  r=render(plan); self.assertLessEqual(r['delta_seconds'],.025); self.assertLess(r['front_speed'],1); print('tail:',r['delta_seconds'],r['boundary_correction_seconds'])
 def test_subtitle_1080_silent(self):
  s=self.d/'test.srt'; s.write_text('1\n00:00:00,000 --> 00:00:00,300\nSynthetic\n'); r=render(self.plan(height=1080,width=1440,video=[{'file':str(self.p),'end':2,'speed':4}],subtitle=str(s))); self.assertEqual(stream(r['output'],'subtitle')['codec_name'],'mov_text'); self.assertEqual(stream(r['output'],'video')['height'],1080)
 def test_confirmation_and_math(self):
  with self.assertRaises(ValueError):render(self.plan(confirmed=False))
  self.assertEqual(tempo(.25),'atempo=0.5,atempo=0.5'); self.assertEqual(tempo(4),'atempo=2,atempo=2')
  self.assertAlmostEqual(compensation(26.54,2,28.54,1.6,.03),26.54/(28.54-2/1.6+.03))
  with self.assertRaises(ValueError):compensation(1,4,1,1)
if __name__=='__main__':unittest.main()
