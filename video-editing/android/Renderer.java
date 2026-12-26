package cn.spinor.xgedit;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.FFmpegKitConfig;
import com.arthenica.ffmpegkit.FFmpegSession;
import com.arthenica.ffmpegkit.FFprobeKit;
import com.arthenica.ffmpegkit.MediaInformation;
import com.arthenica.ffmpegkit.ReturnCode;
import com.arthenica.ffmpegkit.StreamInformation;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CancellationException;

/** Single background job. Paths must be app-private files, never untrusted shell commands. */
public final class Renderer {
    public interface Progress { void update(int percent); }
    private static final int FPS=24, RATE=48000, BYTES_PER_FRAME=RATE/FPS*4;
    private static volatile boolean cancelled;

    public static void cancel() {
        cancelled=true;
        FFmpegKit.cancel();
    }

    private static void check() {
        if(cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException("已取消导出");
    }

    private static String fmt(double value) {
        return String.format(Locale.US,"%.8f",value);
    }

    private static double number(JSONObject obj,String key,double fallback,double min,double max) throws Exception {
        double x=obj.has(key)?obj.getDouble(key):fallback;
        if(!Double.isFinite(x)||x<min||x>max) throw new IOException("请检查参数 "+key);
        return x;
    }

    private static File source(String path) throws IOException {
        File f=new File(path);
        if(!f.isAbsolute()||!f.isFile()||!f.canRead()||f.length()==0)
            throw new IOException("素材不可用，请重新选择："+f.getName());
        return f.getCanonicalFile();
    }

    private static MediaInformation probe(File f) throws IOException {
        check();
        MediaInformation m=FFprobeKit.getMediaInformation(f.getAbsolutePath()).getMediaInformation();
        check();
        if(m==null||m.getStreams()==null) throw new IOException("无法解析媒体："+f.getName());
        return m;
    }

    private static StreamInformation stream(MediaInformation m,String type) {
        for(StreamInformation s:m.getStreams()) if(type.equals(s.getType())) return s;
        return null;
    }

    private static double length(MediaInformation m,StreamInformation s) throws IOException {
        for(String d:new String[]{s.getStringProperty("duration"),m.getDuration()}) {
            if(d==null) continue;
            try {
                double duration=Double.parseDouble(d);
                if(Double.isFinite(duration)&&duration>0) return duration;
            } catch(NumberFormatException ignored) {}
        }
        throw new IOException("无法确定视频时长");
    }

    private static ArrayList<String> command() {
        return new ArrayList<>(Arrays.asList("-hide_banner","-nostdin","-v","error","-y",
            "-filter_threads","2","-filter_complex_threads","2"));
    }

    private static void execute(String stage,ArrayList<String> args) throws IOException {
        check();
        FFmpegSession session=FFmpegKit.executeWithArguments(args.toArray(new String[0]));
        check();
        if(!ReturnCode.isSuccess(session.getReturnCode())) {
            String log=session.getOutput();
            if(log==null||log.trim().isEmpty()) log=session.getFailStackTrace();
            if(log==null) log="请检查存储空间和素材格式";
            throw new IOException(stage+"失败："+log.substring(Math.max(0,log.length()-450)).trim());
        }
    }

    private static String framing(int w,int h,String fit) throws IOException {
        String size=w+":"+h;
        String scale="scale="+size+":force_original_aspect_ratio=";
        String whole=scale+"decrease:force_divisible_by=2";
        switch(fit) {
            case "pad": return whole+",pad="+size+":(ow-iw)/2:(oh-ih)/2,setsar=1";
            case "crop": return scale+"increase:force_divisible_by=2,crop="+size+",setsar=1";
            case "blur":
                String small=(w/4&~1)+":"+(h/4&~1);
                return "split=2[base][front];[base]scale="+small+":force_original_aspect_ratio=increase:force_divisible_by=2,"
                    +"crop="+small+",gblur=sigma=10,eq=brightness=-0.10,scale="+size+",setsar=1[back];"
                    +"[front]"+whole+",setsar=1[fg];[back][fg]overlay=(W-w)/2:(H-h)/2,setsar=1";
            default: throw new IOException("未知画面适配方式");
        }
    }

    private static String subtitleFilter(File work,String path,boolean vertical) throws IOException {
        if(path.isEmpty()) return "";
        File srt=new File(work,"captions.srt");
        if(!srt.getAbsolutePath().matches("[a-zA-Z0-9_./-]+"))
            throw new IOException("请使用应用私有临时目录");
        Files.copy(source(path).toPath(),srt.toPath());
        String config="<fontconfig><dir>/system/fonts</dir><cachedir>"+work.getAbsolutePath()+"</cachedir></fontconfig>";
        Files.write(new File(work,"fonts.conf").toPath(),config.getBytes(StandardCharsets.UTF_8));
        FFmpegKitConfig.setFontconfigConfigurationPath(work.getAbsolutePath());
        String style="FontName=Noto Sans CJK SC,FontSize="+(vertical?11:17)+",Bold=1,Outline=1,Shadow=0,"
            +"MarginV="+(vertical?48:23)+",MarginL=28,MarginR=28";
        return "subtitles=filename="+srt.getAbsolutePath()+":force_style='"+style+"'";
    }

    private static String tempo(double rate) {
        StringBuilder chain=new StringBuilder();
        while(rate<.5){chain.append(",atempo=0.5");rate*=2;}
        while(rate>2){chain.append(",atempo=2");rate/=2;}
        if(rate!=1)chain.append(",atempo=").append(fmt(rate));
        return chain.toString();
    }

    /** Process one source at a time; only the video is compressed here. */
    public static synchronized void render(JSONObject plan,File work,File output,Progress progress) throws Exception {
        cancelled=false;
        JSONArray clips=plan.getJSONArray("video");
        JSONArray layers=plan.optJSONArray("audio");
        if(layers==null) layers=new JSONArray();
        if(clips.length()==0) throw new IOException("请先添加视频");
        int side=plan.optInt("height",720);
        if(side!=720&&side!=1080)throw new IOException("请选择 720 或 1080");
        int w=side,h=side;
        switch(plan.optString("aspect","16:9")){
            case "16:9":w=side*16/9;break;
            case "9:16":h=side*16/9;break;
            case "4:5":h=side*5/4;break;
            case "1:1":break;
            default:throw new IOException("请检查输出画幅");
        }
        if(!work.isDirectory()&&!work.mkdirs())throw new IOException("无法创建工作目录");
        work=work.getCanonicalFile();
        if(output.exists())throw new IOException("目标文件已存在");
        String frame=framing(w,h,plan.optString("fit","pad"));
        String sub=subtitleFilter(work,plan.optString("subtitle",""),h>w);
        Map<File,MediaInformation> cache=new HashMap<>();
        File list=new File(work,"video.txt"),pcm=new File(work,"linked.pcm"),slice=new File(work,"sound.pcm");
        long frames=0;
        if(progress!=null)progress.update(1);
        try(PrintWriter index=new PrintWriter(list,"UTF-8");
            RandomAccessFile main=new RandomAccessFile(pcm,"rw")){
            main.setLength(0);
            for(int i=0;i<clips.length();i++){
                check();
                JSONObject c=clips.getJSONObject(i);
                File src=source(c.getString("file"));
                if(!cache.containsKey(src))cache.put(src,probe(src));
                MediaInformation info=cache.get(src);
                StreamInformation video=stream(info,"video");
                if(video==null)throw new IOException("第 "+(i+1)+" 段没有画面");
                double len=length(info,video);
                double a=number(c,"start",0,0,len);
                double b=Math.min(len,number(c,"end",len,0,len+.2));
                if(b<=a)throw new IOException("第 "+(i+1)+" 段的出点须晚于入点");
                double speed=number(c,"speed",1,.25,4);
                double volume=number(c,"volume",1,0,2);
                long count=Math.max(1,Math.round((b-a)*FPS/speed));
                boolean sound=volume>0&&stream(info,"audio")!=null;
                File part=new File(work,"part"+i+".mp4");
                String vf="setpts=(PTS-STARTPTS)/"+fmt(speed)+",fps="+FPS+",tpad=stop_mode=clone:stop="+count
                    +",trim=end_frame="+count+",format=yuv420p,"+frame;
                // Apply SRT in the final output clock, then restore clip-local timestamps.
                if(!sub.isEmpty()) vf+=",settb=1/24,setpts=PTS+"+frames+","+sub+",setpts=PTS-"+frames;
                ArrayList<String> args=command();
                Collections.addAll(args,"-ss",fmt(a),"-t",fmt(b-a),"-threads","2","-i",src.getPath(),
                    "-map","0:v:0","-vf",vf,"-an","-sn","-dn","-map_metadata","-1","-c:v","libx264",
                    "-pix_fmt","yuv420p","-threads","3","-preset","veryfast","-crf","20","-bf","0",
                    "-video_track_timescale","24000",part.getPath());
                if(sound) Collections.addAll(args,"-map","0:a:0","-vn","-af",
                    "aresample=48000:first_pts=0,aformat=channel_layouts=stereo"+tempo(speed)+",volume="+fmt(volume),
                    "-c:a","pcm_s16le","-f","s16le",slice.getPath());
                execute("第 "+(i+1)+" 段编码",args);
                long before=frames;
                frames+=count;
                long micros=Math.round(frames*1e6/FPS)-Math.round(before*1e6/FPS);
                index.println("file '"+part.getName()+"'");
                index.println("duration "+fmt(micros/1e6));
                if(sound){
                    byte[] buf=new byte[131072];
                    try(InputStream in=new FileInputStream(slice)){
                        for(int n;(n=in.read(buf))!=-1;){check();main.write(buf,0,n);}
                    }
                    slice.delete();
                }
                // Keep every edit on a frame boundary, including clips with no sound.
                main.setLength(frames*BYTES_PER_FRAME);
                main.seek(main.length());
                if(progress!=null)progress.update(1+84*(i+1)/clips.length());
            }
            if(index.checkError())throw new IOException("写入失败，请检查存储空间");
        }
        ArrayList<String> mix=command();
        Collections.addAll(mix,"-f","concat","-safe","1","-i",list.getPath(),
            "-f","s16le","-ar","48000","-ac","2","-i",pcm.getPath());
        StringBuilder graph=new StringBuilder(),labels=new StringBuilder("[1:a]");
        double total=frames/(double)FPS;
        for(int i=0;i<layers.length();i++){
            JSONObject c=layers.getJSONObject(i);
            File src=source(c.getString("file"));
            double delay=number(c,"offset",0,0,total);
            if(delay>=total)throw new IOException("外加音轨起点已超出成片");
            double gain=number(c,"volume",1,0,2);
            Collections.addAll(mix,"-t",fmt(total-delay),"-threads","1","-i",src.getPath());
            graph.append("[").append(i+2).append(":a:0]aresample=48000:first_pts=0,aformat=channel_layouts=stereo,volume=")
                .append(fmt(gain)).append(",adelay=").append(Math.round(delay*1000)).append(":all=1[a").append(i).append("];");
            labels.append("[a").append(i).append("]");
        }
        if(layers.length()>0){
            graph.append(labels).append("amix=inputs=").append(layers.length()+1)
                .append(":duration=first:normalize=0,alimiter=limit=0.94:level=0:attack=0.5[out]");
            Collections.addAll(mix,"-filter_complex",graph.toString(),"-map","0:v:0","-map","[out]");
        }else Collections.addAll(mix,"-map","0:v:0","-map","1:a:0");
        Collections.addAll(mix,"-c:v","copy","-c:a","aac","-b:a","160k","-ar","48000","-ac","2",
            "-movflags","+faststart","-f","mp4",output.getAbsolutePath());
        try {
            execute("混音合成",mix);
            if(progress!=null)progress.update(95);
            MediaInformation result=probe(output);
            StreamInformation video=stream(result,"video"),audio=stream(result,"audio");
            if(video==null||audio==null||!"h264".equals(video.getCodec())||!"aac".equals(audio.getCodec())
                    ||video.getWidth()!=w||video.getHeight()!=h||Math.abs(length(result,video)-total)>.025
                    ||Math.abs(length(result,video)-length(result,audio))>.025)
                throw new IOException("输出尺寸、编码或音画时长校验未通过");
            check();
            if(progress!=null)progress.update(100);
        } catch(Exception failure){
            output.delete();
            throw failure;
        }
    }
}
