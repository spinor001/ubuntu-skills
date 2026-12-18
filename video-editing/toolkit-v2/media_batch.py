"""Process a confirmed GUI selection one file at a time."""
import json
import subprocess
import sys
from pathlib import Path

from engine import probe, render, save_name

MODELS = Path.home() / '.local/share/video-editing'
VIDEO = {'.mp4', '.mov', '.mkv', '.avi', '.webm', '.m4v', '.flv', '.ts', '.mts', '.m2ts', '.mpg', '.mpeg', '.wmv'}


def videos(folder, output='', recursive=False):
    root = Path(folder).resolve()
    skip = Path(output).resolve() if output else None
    def visit(directory):
        for p in sorted(directory.iterdir(), key=lambda f: f.name.casefold()):
            if p.is_symlink() or p.name.startswith('.'):
                continue
            if p.is_file() and p.suffix.lower() in VIDEO:
                yield str(p)
            elif recursive and p.is_dir() and p != skip and p.name != 'output':
                yield from visit(p)
    return list(visit(root))


def process_file(path, job):
    source = Path(path).resolve(strict=True)
    folder = job.get('output')
    command = job['command']
    if command == 'render':
        if job.get('confirmed') is not True:
            raise ValueError('请先确认剪辑点和轨道')
        audio = any(s['codec_type'] == 'audio' for s in probe(source)['streams'])
        clip = dict(file=str(source), speed=job['speed'], reverse=job['reverse'])
        return render(dict(confirmed=True, video=[clip], audio=[clip] if audio else [],
                           height=job['height'], style=job['style'], output_dir=folder,
                           allow_end_trim=job.get('allow_end_trim', False)))['output']
    stem = save_name(source, folder).with_suffix('')
    suffix, args = {
        'subtitles': ('.srt', ['--model', MODELS/'whisper-small']),
        'extract': ('.wav', []),
        'separate': ('', ['--repo', MODELS/'htdemucs'])
    }[command]
    target = str(stem) + suffix
    subprocess.run([sys.executable, Path(__file__).with_name('main.py'), command,
                    source, target, *args], check=True)
    return target


def batch(job):
    failed = 0
    paths = job['paths']
    for index, path in enumerate(paths, 1):
        print(f'[{index}/{len(paths)}] {path}', flush=True)
        try:
            print('已保存', process_file(path, job), flush=True)
        except Exception as exc:
            failed += 1
            print(f'失败 {path}  {exc}', flush=True)
    print(f'成功 {len(paths)-failed} 项，失败 {failed} 项', flush=True)
    return int(bool(failed))


if __name__ == '__main__':
    sys.exit(batch(json.load(sys.stdin)))
