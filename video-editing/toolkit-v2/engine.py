"""Local-only shared renderer; JSON times in seconds, half-open intervals."""
import datetime, json, math, shutil, subprocess, tempfile
from pathlib import Path

STYLES={'natural':'null','cinema':'eq=contrast=1.12:saturation=.9','retro':'colorbalance=rs=.08:bs=-.08','mono':'hue=s=0','bright':'eq=brightness=.04:contrast=1.05','soft':'eq=contrast=.92:saturation=.85'}
def run(*args):
    subprocess.run(['ffmpeg','-hide_banner','-loglevel','error','-nostdin','-y',*map(str,args)],check=True)
def local(p):
    p=Path(p).resolve(strict=True)
    if not p.is_file(): raise ValueError('Local file required')
    return p
def probe(p):
    return json.loads(subprocess.check_output(['ffprobe','-v','error','-show_streams','-show_format','-of','json',str(local(p))]))
def stream(p,kind):
    return next(s for s in probe(p)['streams'] if s['codec_type']==kind)
def duration(p,kind):
    s=stream(p,kind)
    return float(s['duration']) if s.get('duration') not in (None,'N/A') else float(probe(p)['format']['duration'])
def number(x,lo,hi):
    x=float(x)
    if not math.isfinite(x) or not lo<=x<=hi: raise ValueError('Number out of range')
    return x
def tempo(p):
    p=number(p,.25,4); f=[]
    while p>2: f.append(2); p/=2
    while p<.5: f.append(.5); p/=.5
    return ','.join(f'atempo={x:.12g}' for x in f+[p])
def compensation(a,b,t,q,c=0):
    q=number(q,1,4); c=number(c,0,1); den=t-b/q+c
    if min(a,b,t)<=0 or t<=b/q or c>=min(den,b/q): raise ValueError('Invalid tail budget')
    return number(a/den,.25,4)
def clip(c,kind):
    src=local(c['file']); length=duration(src,kind)
    a=number(c.get('start',0),0,length); b=number(c.get('end',length),0,length)
    if b<=a: raise ValueError('Empty clip')
    if c.get('reverse') and b-a>30: raise ValueError('Reverse clips limited to 30 seconds (RAM)')
    return src,a,b,number(c.get('speed',1),.25,4)
def save_name(src,folder=None):
    d=Path(folder).resolve() if folder else Path(src).resolve().parent/'output'; d.mkdir(parents=True,exist_ok=True)
    return d/(Path(src).stem+'_'+datetime.datetime.now().strftime('%Y%m%d_%H%M%S_%f')+'.mp4')
def publish(src,out):
    # Exclusive creation; clean up only the file we created if copying fails.
    with out.open('xb') as dst:
        try:
            with src.open('rb') as f: shutil.copyfileobj(f,dst)
        except BaseException:
            dst.close(); out.unlink(); raise

def render(plan):
    if plan.get('confirmed') is not True: raise ValueError('Confirm cuts first')
    clips=plan['video']; fps=int(number(plan.get('fps',24),1,60)); h=int(plan.get('height',1080))
    if h not in (720,1080): raise ValueError('Choose 720 or 1080')
    w=int(plan.get('width',h*16//9)); style=STYLES[plan.get('style','natural')]
    if not clips or w<=0 or w%2 or w>4096: raise ValueError('Invalid geometry or empty video')
    out=save_name(clips[0]['file'],plan.get('output_dir')); report={}
    with tempfile.TemporaryDirectory() as tmp:
        d=Path(tmp); parts=[]; video=d/'video.mp4'
        if plan.get('copy_video'):
            c=clips[0]; src,a,b,s=clip(c,'video'); v=stream(src,'video')
            if len(clips)!=1 or a!=0 or abs(b-duration(src,'video'))>1e-6 or s!=1 or v['codec_name']!='h264' or any(k in c for k in ('reverse','crop','delogo')) or any(k in plan for k in ('height','width','fps','style','dehaze')): raise ValueError('Copy requires unchanged full H264 video')
            run('-i',src,'-an','-map','0:v:0','-c:v','copy',video)
        else:
            for i,c in enumerate(clips):
                src,a,b,s=clip(c,'video'); f=[f'trim=start={a}:end={b}','setpts=PTS-STARTPTS']
                if c.get('reverse'): f+=['reverse','setpts=PTS-STARTPTS']
                for key in ('crop','delogo'):
                    if key not in c: continue
                    x,y,cw,ch=map(int,c[key]); v=stream(src,'video')
                    if min(x,y)<0 or min(cw,ch)<=0 or x+cw>int(v['width']) or y+ch>int(v['height']): raise ValueError('Invalid rectangle')
                    f += [f'crop={cw}:{ch}:{x}:{y}' if key=='crop' else f'delogo=x={x}:y={y}:w={cw}:h={ch}']
                f += [f'setpts=PTS/{s}',f'scale={w}:{h}:force_original_aspect_ratio=decrease:force_divisible_by=2',f'pad={w}:{h}:(ow-iw)/2:(oh-ih)/2','setsar=1',f'fps={fps}',style]
                if plan.get('dehaze'): f+=['eq=contrast=1.15:saturation=1.08'] # approximation, not physical dehazing
                p=d/f'v{i}.mp4'; run('-i',src,'-an','-vf',','.join(f),'-c:v','libx264','-pix_fmt','yuv420p','-crf','18',p); parts.append(p)
            listing=d/'concat.txt'; listing.write_text(''.join(f"file '{p.name}'\n" for p in parts))
            run('-f','concat','-safe','1','-i',listing,'-c','copy',video)
        t=duration(video,'video'); tracks=[]
        for i,c in enumerate(plan.get('audio',[])):
            src,a,b,s=clip(c,'audio'); f=[f'atrim=start={a}:end={b}','asetpts=PTS-STARTPTS']
            if c.get('reverse'): f+=['areverse','asetpts=PTS-STARTPTS']
            f += [tempo(s),'aresample=48000','aformat=channel_layouts=stereo',f'volume={number(c.get("volume",1),0,4)}']
            length=(b-a)/s
            for key,kind in [('fade_in','in'),('fade_out','out')]:
                fade=number(c.get(key,0),0,length)
                if fade: f += [f'afade=t={kind}:st={0 if kind=="in" else length-fade}:d={fade}']
            delay=round(number(c.get('offset',0),0,t)*1000); f += [f'adelay={delay}:all=1']
            p=d/f'a{i}.wav'; run('-i',src,'-vn','-af',','.join(f),'-c:a','pcm_s24le',p); tracks.append(p)
        if not tracks:
            p=d/'silence.wav'; run('-f','lavfi','-i','anullsrc=r=48000:cl=stereo','-t',t,p); tracks.append(p)
        args=[x for p in tracks for x in ('-i',p)]; mixed=d/'mix.wav'
        run(*args,'-filter_complex',''.join(f'[{i}:a]' for i in range(len(tracks)))+f'amix=inputs={len(tracks)}:duration=longest:normalize=1[a]','-map','[a]','-c:a','pcm_s24le',mixed)
        if plan.get('tail'):
            if len(plan.get('audio',[]))!=1: raise ValueError('Tail compensation requires one dialogue track')
            tail=plan['tail']; total=duration(mixed,'audio'); b=float(tail['seconds']); q=float(tail['speed']); c=float(tail.get('crossfade',0)); a=total-b; p=compensation(a,b,t,q,c)
            fixed=d/'fixed.wav'; graph=f'[0:a]asplit=2[x][y];[x]atrim=end={a},asetpts=PTS-STARTPTS,{tempo(p)}[head];[y]atrim=start={a},asetpts=PTS-STARTPTS,{tempo(q)}[tail];[head][tail]'+(f'acrossfade=d={c}:c1=tri:c2=tri' if c else 'concat=n=2:v=0:a=1')+'[a]'
            run('-i',mixed,'-filter_complex',graph,'-map','[a]','-c:a','pcm_s24le',fixed); mixed=fixed; report.update(front_speed=p,crossfade=c)
        correction=t-duration(mixed,'audio'); report['boundary_correction_seconds']=correction
        if plan.get('tail') and abs(correction)>number(plan.get('max_boundary_correction',.05),0,.1): raise ValueError('Tail boundary correction exceeds budget')
        if correction<-.001 and plan.get('allow_end_trim') is not True: raise ValueError('Audio would be cut; confirm allow_end_trim or adjust timeline')
        result=d/'result.mp4'; args=['-i',video,'-i',mixed,'-map','0:v','-map','1:a']
        if plan.get('subtitle'):
            args=['-i',video,'-i',mixed,'-i',local(plan['subtitle']),'-map','0:v','-map','1:a','-map','2:s:0','-c:s','mov_text']
        run(*args,'-c:v','copy','-af',f'apad,atrim=duration={t}','-c:a','aac','-b:a','192k','-movflags','+faststart',result)
        v=stream(result,'video'); a=stream(result,'audio'); delta=abs(float(v['duration'])-float(a['duration']))
        if (v['codec_name'],a['codec_name'])!=('h264','aac') or delta>.025 or (not plan.get('copy_video') and (v['width'],v['height'])!=(w,h)): raise ValueError('Output validation failed')
        run('-xerror','-i',result,'-map','0:v:0','-map','0:a:0','-f','null','-'); publish(result,out)
    return dict(report,output=str(out),delta_seconds=delta,listening='not verified',lip_sync='not verified')
