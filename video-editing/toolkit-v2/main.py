import argparse,json,sys,subprocess
from pathlib import Path
from engine import render,local

def subtitles(source,target,model):
    from faster_whisper import WhisperModel
    def stamp(t):
        ms=round(t*1000); return f'{ms//3600000:02}:{ms//60000%60:02}:{ms//1000%60:02},{ms%1000:03}'
    segments,_=WhisperModel(str(local_model(model)),device='cpu',compute_type='int8',local_files_only=True).transcribe(str(local(source)))
    with Path(target).open('x') as f:
        for i,s in enumerate(segments,1): f.write(f'{i}\n{stamp(s.start)} --> {stamp(s.end)}\n{s.text.strip()}\n\n')
def local_model(p):
    p=Path(p).resolve(strict=True)
    if not p.is_dir(): raise ValueError('Local model directory required')
    return p

def main():
    p=argparse.ArgumentParser(); sub=p.add_subparsers(dest='cmd',required=True)
    for name in ('render','batch'):
        s=sub.add_parser(name); s.add_argument('plans',nargs='+')
    s=sub.add_parser('extract'); s.add_argument('source'); s.add_argument('target')
    s=sub.add_parser('subtitles'); s.add_argument('source'); s.add_argument('target'); s.add_argument('--model',required=True)
    s=sub.add_parser('library'); s.add_argument('folder')
    s=sub.add_parser('separate'); s.add_argument('source'); s.add_argument('folder'); s.add_argument('--repo',required=True); s.add_argument('--model',default='htdemucs')
    s=sub.add_parser('preview'); s.add_argument('source')
    sub.add_parser('gui').add_argument('project',nargs='?'); a=p.parse_args()
    if a.cmd in ('render','batch'):
        failed=False
        for f in a.plans:
            try: print(json.dumps(render(json.loads(Path(f).read_text())),ensure_ascii=False))
            except Exception as e: print(f'{f}: {e}',file=sys.stderr); failed=True
        return int(failed)
    if a.cmd=='extract':
        subprocess.run(['ffmpeg','-nostdin','-n','-i',str(local(a.source)),'-vn','-c:a','pcm_s24le',a.target],check=True)
    elif a.cmd=='subtitles': subtitles(a.source,a.target,a.model)
    elif a.cmd=='library':
        print(json.dumps([str(x.resolve()) for x in Path(a.folder).rglob('*') if x.is_file() and x.suffix.lower() in ('.wav','.mp3','.flac','.m4a','.mp4','.mov','.mkv')],ensure_ascii=False,indent=2))
    elif a.cmd=='separate':
        folder=Path(a.folder); folder.mkdir(parents=True,exist_ok=False)
        subprocess.run([sys.executable,'-m','demucs.separate','--repo',str(local_model(a.repo)),'-n',a.model,'--two-stems','vocals','-o',str(folder),str(local(a.source))],check=True)
    elif a.cmd=='preview':
        subprocess.run(['ffplay','-autoexit','-vf','setpts=4*PTS','-af','atempo=.5,atempo=.5',str(local(a.source))],check=True)
    elif a.cmd=='gui':
        from gui import launch
        launch(a.project)
    return 0
if __name__=='__main__': sys.exit(main())
