import importlib.util
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from engine import run, stream
from media_batch import batch, videos


class MediaBatch(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.media = self.root/'素材 A'
        self.media.mkdir()
        self.out = self.media/'成片'
        self.out.mkdir()
        self.src = self.media/'测试.MP4'
        run('-f','lavfi','-i','testsrc2=size=160x120:rate=24',
            '-f','lavfi','-i','sine=frequency=440','-t',1,'-c:v','libx264','-c:a','aac',self.src)
        self.sub = self.media/'sub'
        self.sub.mkdir()
        self.silent = self.sub/'测试.mp4'
        run('-i',self.src,'-an','-c:v','copy',self.silent)

    def test_recursive_and_failure(self):
        (self.out/'ignored.mp4').touch()
        (self.media/'output').mkdir()
        (self.media/'output'/'ignored.mov').touch()
        (self.media/'notes.txt').touch()
        self.assertEqual(videos(self.media), [str(self.src)])
        self.assertCountEqual(videos(self.media,self.out,True), [str(self.src),str(self.silent)])
        self.assertEqual(batch(dict(command='extract',output=self.out,
                                    paths=[self.root/'missing.mp4',self.src])),1)
        self.assertEqual(len(list(self.out.glob('*.wav'))),1)

    @unittest.skipUnless(importlib.util.find_spec('PySide6'), 'Qt optional')
    def test_gui(self):
        with patch.dict(os.environ, QT_QPA_PLATFORM='offscreen', XDG_CONFIG_HOME=str(self.root)):
            import gui as g
            warning = patch.object(g.QMessageBox, 'warning', side_effect=lambda w,t,e: self.fail(e))
            warning.start()
            self.addCleanup(warning.stop)
            app = g.QApplication.instance() or g.QApplication([])
            w = g.create_window()
            def click(text, index=0):
                [b for b in w.findChildren(g.QPushButton) if b.text()==text][index].click()
            with patch.object(g.QFileDialog,'getExistingDirectory',
                              side_effect=[str(self.media),str(self.out)]):
                click('选择')
                click('选择',1)
            w.close()
            w = g.create_window()
            self.assertTrue({str(self.media),str(self.out)} <=
                            {x.text() for x in w.findChildren(g.QLineEdit)})
            click('导入素材目录')
            with patch.object(g.QFileDialog,'getOpenFileNames',
                              return_value=([str(self.src),str(self.silent)],'')):
                click('打开视频（多选）')
            queue = w.findChild(g.QListWidget)
            self.assertEqual(queue.count(),2)
            click('全不选')
            self.assertEqual(queue.item(0).checkState(),g.Qt.Unchecked)
            click('全选')
            process = w.findChild(g.QProcess)
            with patch.object(g.QMessageBox,'question',return_value=g.QMessageBox.Yes):
                click('开始处理')
                self.assertTrue(process.waitForFinished(60000))
                self.assertEqual(process.exitCode(),0)
            outputs = list(self.out.glob('测试_*.mp4'))
            self.assertEqual(len(outputs),2)
            for f in outputs:
                self.assertEqual(stream(f,'video')['height'],1080)
                self.assertEqual(stream(f,'audio')['codec_name'],'aac')
            click('清空列表')
            self.assertEqual(queue.count(),0)
            w.close()
