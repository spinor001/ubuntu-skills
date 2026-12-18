"""End-to-end checks using only generated media."""
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from engine import STYLES, duration, render, run, stream

CLI = Path(__file__).with_name('main.py')


class Features(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)
        self.src = self.folder / 'demo.mp4'
        run('-f', 'lavfi', '-i', 'testsrc2=size=160x120:rate=24',
            '-f', 'lavfi', '-i', 'sine=frequency=440:sample_rate=48000',
            '-t', 2, '-c:v', 'libx264', '-c:a', 'aac', self.src)
        self.plan = dict(confirmed=True, height=720, width=960,
                         video=[dict(file=str(self.src), end=1)])

    def cli(self, *args):
        return subprocess.run([sys.executable, CLI, *args], capture_output=True, text=True)

    def test_styles_and_speed(self):
        for name, speed in zip(STYLES, (.25, 4, 1, 2, .5, 1)):
            with self.subTest(style=name):
                self.plan['video'][0].update(speed=speed, delogo=[10, 10, 20, 20])
                result = render(dict(self.plan, style=name))
                self.assertAlmostEqual(duration(result['output'], 'video'), 1/speed, delta=1/24)

    def test_batch_continues_and_library(self):
        paths = [self.folder / f'{i}.json' for i in range(3)]
        for i, path in enumerate(paths):
            path.write_text(json.dumps(dict(self.plan, confirmed=i != 1)))
        result = self.cli('batch', *paths)
        self.assertEqual(result.returncode, 1)
        self.assertIn('Confirm cuts first', result.stderr)
        outputs = {json.loads(line)['output'] for line in result.stdout.splitlines()}
        self.assertEqual(len(outputs), 2)
        wav = self.folder / 'original.wav'
        self.assertEqual(self.cli('extract', self.src, wav).returncode, 0)
        self.assertEqual(stream(wav, 'audio')['codec_name'], 'pcm_s24le')
        self.assertEqual(set(json.loads(self.cli('library', self.folder).stdout)),
                         outputs | {str(wav), str(self.src)})

    def test_audio_trim_guard(self):
        with self.assertRaisesRegex(ValueError, 'Audio would be cut'):
            render(dict(self.plan, audio=[dict(file=str(self.src))]))
