package cn.spinor.xgedit;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;

public class Main extends Activity {
    static final int BG=0xff10151e,PANEL=0xff1d2735,ACCENT=0xff61e5c0,WHITE=0xfff2f6fa,
        DIM=0xffa4b4c8,INK=0xff072d28,VIDEO=11,VOICE=12,MUSIC=13,SRT=14;
    final Handler ui=new Handler(Looper.getMainLooper());
    final String[] shapes={"16:9","9:16","1:1","4:5"}, fits={"pad","blur","crop"};
    final String[] fitLabels={"完整补边","模糊背景","居中铺满"};
    final double[] rates={.25,.5,.75,1,1.25,1.5,2,3,4};
    final ArrayList<JSONObject> clips=new ArrayList<>();
    final JSONObject[] layers=new JSONObject[2];
    JSONObject sub;
    int selected,shape,fit,side=720;
    long position;
    boolean loading,prepared,wasBusy;
    SharedPreferences prefs;
    VideoView video;
    MediaPlayer player;
    TrimBar trim;
    HorizontalScrollView strip;
    LinearLayout cards,body;
    TextView empty,play,timing,duration,speed,volume,aspect,scale,quality,info,voice,music,subtitle,export,last,filename;
    ProgressBar progress;
    File assets;
    int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    GradientDrawable box(int color,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    LinearLayout line(int height,int margin){
        LinearLayout b=new LinearLayout(this);b.setGravity(Gravity.CENTER_VERTICAL);
        add(b,height,margin);return b;
    }
    void add(View v,int h,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,h<0?-2:dp(h));p.topMargin=dp(top);body.addView(v,p);
    }
    TextView label(String s,int sz,int color,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(sz);
        t.setGravity(Gravity.CENTER_VERTICAL);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    TextView field(LinearLayout row,String s,int sz,int color,float weight){
        TextView v=label(s,sz,color,false);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(v,new LinearLayout.LayoutParams(0,-1,weight));return v;
    }
    TextView btn(LinearLayout row,String text,float weight,boolean primary,Runnable fn){
        TextView v=field(row,text,14,primary?INK:WHITE,weight);
        v.setBackground(box(primary?ACCENT:PANEL,10));v.setGravity(Gravity.CENTER);
        if(primary)v.setTypeface(Typeface.DEFAULT_BOLD);
        if(row.getChildCount()>1)((LinearLayout.LayoutParams)v.getLayoutParams()).leftMargin=dp(6);
        v.setOnClickListener(view->{if(!loading&&!Export.busy)fn.run();});
        return v;
    }
    void say(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    static JSONObject put(JSONObject obj,String key,Object x){
        try{return obj.put(key,x);}catch(JSONException e){throw new IllegalArgumentException(e);}
    }
    JSONObject current(){return clips.isEmpty()?null:clips.get(selected);}
    long ms(String key){return Math.round(current().optDouble(key)*1000);}
    static String clock(long n){return String.format(Locale.US,"%02d:%02d.%d",n/60000,n/1000%60,n/100%10);}
    static String fmt(double x){return String.format(Locale.US,"%.2f",x).replaceAll("0+$","").replaceAll("\\.$","");}
    double length(){
        double t=0;
        for(JSONObject c:clips)t+=Math.max(1,Math.round((c.optDouble("end")-c.optDouble("start"))*24/c.optDouble("speed")))/24.;
        return t;
    }
    JSONObject plan(){
        JSONObject p=new JSONObject();
        put(p,"video",new JSONArray(clips));JSONArray a=new JSONArray();
        for(int i=0;i<2;i++)if(layers[i]!=null){a.put(layers[i]);put(p,"layer"+i,layers[i]);}
        put(p,"audio",a);put(p,"height",side);put(p,"aspect",shapes[shape]);put(p,"fit",fits[fit]);put(p,"selected",selected);
        if(sub!=null){put(p,"sub",sub);put(p,"subtitle",sub.optString("file"));}
        if(!clips.isEmpty())put(p,"name",clips.get(0).optString("name").replaceFirst("\\.[^.]+$",""));
        return p;
    }
    void save(){prefs.edit().putString("draft",plan().toString()).apply();}
    void restore(){
        try{
            JSONObject p=new JSONObject(prefs.getString("draft","{}"));
            JSONArray v=p.optJSONArray("video");
            if(v==null)return;
            for(int i=0;i<v.length();i++)clips.add(v.getJSONObject(i));
            selected=Math.max(0,Math.min(clips.size()-1,p.optInt("selected")));
            side=p.optInt("height",720);shape=Math.max(0,Arrays.asList(shapes).indexOf(p.optString("aspect")));
            fit=Math.max(0,Arrays.asList(fits).indexOf(p.optString("fit")));
            sub=p.optJSONObject("sub");
            for(int i=0;i<2;i++)layers[i]=p.optJSONObject("layer"+i);
        }catch(Exception e){say("草稿读取失败");}
    }
    @Override public void onCreate(Bundle bundle){
        super.onCreate(bundle);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        prefs=getSharedPreferences("edit",MODE_PRIVATE);
        assets=new File(getFilesDir(),"media");assets.mkdirs();
        if(!Export.busy){
            File[] stale=getCacheDir().listFiles();
            if(stale!=null)for(File f:stale)if(f.getName().startsWith("render-"))Export.clean(f);
        }
        restore();
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14),dp(8),dp(14),dp(26));scroll.addView(body);setContentView(scroll);
        LinearLayout header=line(41,1);
        TextView title=field(header,"修狗剪辑",22,WHITE,1.45f);title.setTypeface(Typeface.DEFAULT_BOLD);
        btn(header,"新建",.67f,false,this::reset);
        export=btn(header,"导出 MP4",1.1f,true,this::confirm);
        export.setOnClickListener(v->{if(Export.busy)cancel();else if(!loading)confirm();});
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        add(progress,6,4);progress.setVisibility(View.GONE);
        FrameLayout frame=new FrameLayout(this);frame.setBackgroundColor(0xff070b10);
        video=new VideoView(this);frame.addView(video,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        empty=label("＋  导入视频\n\n从相册或文件选择，可多选",16,ACCENT,true);
        empty.setGravity(Gravity.CENTER);empty.setBackground(box(0xff142b30,14));empty.setOnClickListener(v->pick(VIDEO));
        frame.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        frame.setOnClickListener(v->playPause());
        add(frame,Math.max(164,Math.min(256,getResources().getConfiguration().screenHeightDp*29/100)),13);
        LinearLayout row=line(36,8);
        play=btn(row,"▶ 播放",1,false,this::playPause);
        filename=field(row,"",13,DIM,2);filename.setPadding(dp(8),0,0,0);
        duration=field(row,"",13,ACCENT,1.1f);duration.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        trim=new TrimBar(this);add(trim,76,8);
        trim.setListener((a,b,pos,done)->{
            if(current()==null||Export.busy||loading)return;
            pause();put(current(),"start",a/1000.);put(current(),"end",b/1000.);
            position=pos;trim.setPosition(pos);
            if(done){seek(pos);save();refreshCards();}
            times();
        });
        timing=label("",12,DIM,false);timing.setGravity(Gravity.CENTER);add(timing,27,0);
        LinearLayout edit=line(38,2);
        btn(edit,"分割",1,false,this::split);
        speed=btn(edit,"变速",1,false,this::rate);
        volume=btn(edit,"原声",1,false,this::gain);
        btn(edit,"整段",1,false,()->{if(current()!=null){put(current(),"start",0);put(current(),"end",current().optLong("length")/1000.);load();}});
        LinearLayout labelRow=line(33,8);
        field(labelRow,"片段顺序    ·    点按切换，长按调整",13,DIM,1);
        TextView plus=label("＋ 添加",14,ACCENT,true);
        plus.setOnClickListener(v->pick(VIDEO));labelRow.addView(plus,new LinearLayout.LayoutParams(dp(62),-1));
        strip=new HorizontalScrollView(this);strip.setHorizontalScrollBarEnabled(false);cards=new LinearLayout(this);
        strip.addView(cards);add(strip,44,1);
        LinearLayout layout=line(38,12);
        aspect=btn(layout,"",1,false,()->choose("成片比例",shapes,shape,x->{shape=x;refresh();}));
        scale=btn(layout,"",1.2f,false,()->choose("画面适配",fitLabels,fit,x->{fit=x;refresh();}));
        quality=btn(layout,"",1,false,()->choose("输出短边 · 24 帧",new String[]{"720 px","1080 px"},side==720?0:1,x->{side=x==0?720:1080;refresh();}));
        LinearLayout tracks=line(39,8);
        voice=btn(tracks,"＋ 配音",1,false,()->layer(0));music=btn(tracks,"＋ 音乐",1,false,()->layer(1));
        subtitle=btn(tracks,"＋ 字幕",1,false,this::caption);
        info=label("预览当前原片，画幅、叠音和字幕在导出时合成",12,DIM,false);add(info,-1,11);
        LinearLayout outputs=line(40,12);
        last=btn(outputs,"查看上次成片",1,false,()->openLast(false));
        btn(outputs,"分享成片",1,false,()->openLast(true));
        btn(outputs,"剪辑说明",1,false,()->new AlertDialog.Builder(this).setTitle("修狗剪辑 · 手机版 1.0").setMessage("拖动绿色手柄裁剪，点击缩略图定位，再点分割。长按片段可移动、复制或移除。\n\n播放预览当前原片。速度、音轨、字幕与画幅在导出时合成。字幕请使用对齐成片的 UTF-8 SRT。\n\n自动保存一份草稿，素材副本保存在应用内。新建可清除副本。\n\n本机处理 · FFmpegKit 6.0-2 full-gpl").setPositiveButton("知道了",null).show());
        video.setOnCompletionListener(mp->{play.setText("▶ 播放");if(current()!=null)seek(ms("start"));});
        video.setOnErrorListener((mp,what,extra)->{prepared=false;info.setText("系统播放器不支持此素材，可尝试导出");return true;});
        load();
        if(bundle==null)shared(getIntent());
    }
    interface Choice {void select(int i);}
    void choose(String title,String[] names,int curr,Choice cb){
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names,curr,(d,i)->{d.dismiss();cb.select(i);}).setNegativeButton("取消",null).show();
    }
    void seek(long t){
        position=t;
        if(prepared&&player!=null)try{player.seekTo(t,MediaPlayer.SEEK_CLOSEST);}catch(IllegalStateException ignored){}
        trim.setPosition(t);times();
    }
    void pause(){
        if(prepared&&video.isPlaying())video.pause();
        play.setText("▶ 播放");
    }
    void playPause(){
        if(loading||Export.busy)return;
        if(current()==null){pick(VIDEO);return;}
        if(!prepared){say("视频尚未就绪");return;}
        if(video.isPlaying()){pause();return;}
        if(position<ms("start")||position>=ms("end")-60)seek(ms("start"));
        video.start();play.setText("Ⅱ 暂停");
    }
    void load(){
        pause();prepared=false;player=null;video.stopPlayback();
        JSONObject c=current();
        video.setVisibility(c==null?View.GONE:View.VISIBLE);
        empty.setVisibility(c==null?View.VISIBLE:View.GONE);
        if(c!=null){
            position=ms("start");
            trim.setSource(c.optString("file"),c.optLong("length"),position,ms("end"));
            video.setOnPreparedListener(mp->{
                if(c!=current())return;
                player=mp;prepared=true;mp.setVolume((float)c.optDouble("volume"),(float)c.optDouble("volume"));
                seek(position);
            });
            video.setVideoPath(c.optString("file"));
        }else{position=0;trim.setSource(null,0,0,0);}
        refresh();
    }
    void times(){
        duration.setText("总长 "+fmt(length())+"s");
        timing.setText(current()==null?"拖动时间线两端裁剪  ·  轻触定位":
            "入 "+clock(ms("start"))+"      当前 "+clock(position)+"      出 "+clock(ms("end")));
    }
    void refresh(){
        JSONObject c=current();
        filename.setText(c==null?"未添加素材":c.optString("name"));
        speed.setText(c==null?"变速":fmt(c.optDouble("speed"))+" ×");
        volume.setText(c==null?"原声":"声 "+Math.round(c.optDouble("volume")*100)+"%");
        aspect.setText(shapes[shape]);scale.setText(fitLabels[fit]);quality.setText(side+" px");
        voice.setText(layers[0]==null?"＋ 配音":"✓ 配音");
        music.setText(layers[1]==null?"＋ 音乐":"✓ 音乐");
        subtitle.setText(sub==null?"＋ 字幕":"✓ 字幕");
        times();refreshCards();save();
    }
    void refreshCards(){
        cards.removeAllViews();
        if(clips.isEmpty()){
            TextView t=label("  ＋   添加第一个片段",14,ACCENT,false);t.setOnClickListener(v->pick(VIDEO));
            cards.addView(t,new LinearLayout.LayoutParams(dp(260),-1));
        }
        for(int i=0;i<clips.size();i++){
            int k=i;JSONObject c=clips.get(i);
            String s=String.format(Locale.US,"%02d   %.1fs",i+1,(c.optDouble("end")-c.optDouble("start"))/c.optDouble("speed"));
            TextView t=label(s,13,k==selected?ACCENT:WHITE,true);t.setGravity(Gravity.CENTER);
            GradientDrawable b=box(k==selected?0xff173e3c:PANEL,9);if(k==selected)b.setStroke(dp(1),ACCENT);t.setBackground(b);
            t.setOnClickListener(v->{if(!loading&&!Export.busy){selected=k;load();}});
            t.setOnLongClickListener(v->{if(!loading&&!Export.busy)order(k);return true;});
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(88),-1);p.rightMargin=dp(6);cards.addView(t,p);
        }
        strip.post(()->strip.smoothScrollTo(Math.max(0,dp(94*selected)-strip.getWidth()/2+dp(45)),0));
    }
    void order(int k){
        new AlertDialog.Builder(this).setTitle("片段 "+(k+1)).setItems(new String[]{"向前移","向后移","复制片段","移除片段"},(d,i)->{
            selected=k;
            if(i<2){int n=k+(i==0?-1:1);if(n>=0&&n<clips.size()){Collections.swap(clips,n,k);selected=n;}}
            if(i==2){clips.add(k+1,copy(clips.get(k)));selected++;}
            if(i==3){clips.remove(k);selected=Math.max(0,k-1);}
            load();
        }).show();
    }
    JSONObject copy(JSONObject c){
        try{return new JSONObject(c.toString());}catch(JSONException e){throw new IllegalStateException(e);}
    }
    void split(){
        if(current()==null)return;
        pause();long t=position;
        if(t-ms("start")<300||ms("end")-t<300){say("请在片段内部定位，两端至少留 0.3 秒");return;}
        JSONObject other=copy(current());
        put(current(),"end",t/1000.);put(other,"start",t/1000.);clips.add(++selected,other);load();
    }
    void rate(){
        if(current()==null)return;
        pause();String[] names=new String[rates.length];int at=0;
        for(int i=0;i<rates.length;i++){names[i]=fmt(rates[i])+" ×";if(current().optDouble("speed")==rates[i])at=i;}
        choose("片段变速 · 保留音调",names,at,i->{put(current(),"speed",rates[i]);refresh();});
    }
    void gain(){
        if(current()==null)return;
        pause();choose("原声音量",new String[]{"静音","25%","50%","75%","100%","125%","150%","175%","200%"},(int)(current().optDouble("volume")*4),
            i->{put(current(),"volume",i*.25);load();});
    }
    void layer(int i){
        if(layers[i]==null){pick(VOICE+i);return;}
        pause();JSONObject l=layers[i];
        LinearLayout form=new LinearLayout(this);form.setPadding(dp(23),dp(12),dp(23),0);form.setOrientation(LinearLayout.VERTICAL);
        TextView desc=label("",15,ACCENT,false);form.addView(desc);
        SeekBar gain=new SeekBar(this);gain.setMax(200);gain.setProgress((int)Math.round(100*l.optDouble("volume")));form.addView(gain);
        TextView start=label("",15,WHITE,false);form.addView(start);
        SeekBar offset=new SeekBar(this);offset.setMax(Math.max(0,(int)(length()*10)-1));
        offset.setProgress((int)Math.round(l.optDouble("offset")*10));form.addView(offset);
        SeekBar.OnSeekBarChangeListener change=new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean u){
                desc.setText("音量   "+gain.getProgress()+"%");start.setText("成片起点   "+fmt(offset.getProgress()*.1)+" 秒");
            }
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        };
        gain.setOnSeekBarChangeListener(change);offset.setOnSeekBarChangeListener(change);change.onProgressChanged(null,0,false);
        new AlertDialog.Builder(this).setTitle(l.optString("name")).setView(form)
            .setNeutralButton("移除",(d,j)->{layers[i]=null;refresh();})
            .setNegativeButton("替换",(d,j)->pick(VOICE+i))
            .setPositiveButton("应用",(d,j)->{put(l,"volume",gain.getProgress()/100.);put(l,"offset",offset.getProgress()/10.);refresh();}).show();
    }
    void caption(){
        if(sub==null){pick(SRT);return;}
        new AlertDialog.Builder(this).setTitle(sub.optString("name")).setMessage("请使用对齐成片的 UTF-8 SRT，字幕将压入画面。")
            .setPositiveButton("替换",(d,i)->pick(SRT)).setNegativeButton("移除",(d,i)->{sub=null;refresh();}).show();
    }
    void reset(){
        pause();
        new AlertDialog.Builder(this).setTitle("清空当前草稿？")
            .setMessage("草稿会在本机自动保存。新建会移除当前草稿及其素材副本，原文件和已导出的视频不受影响。")
            .setNegativeButton("取消",null).setPositiveButton("清空并新建",(d,i)->{
                clips.clear();selected=0;sub=null;layers[0]=layers[1]=null;fit=shape=0;side=720;load();
                File[] fs=assets.listFiles();if(fs!=null)for(File f:fs)f.delete();
            }).show();
    }
    void pick(int kind){
        if(loading||Export.busy)return;
        pause();
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(kind==VIDEO?"video/*":kind==SRT?"*/*":"audio/*");
        if(kind==VIDEO)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{startActivityForResult(i,kind);}catch(ActivityNotFoundException e){say("未找到系统文件选择器");}
    }
    void shared(Intent i){
        ArrayList<Uri> paths=new ArrayList<>();
        if(Intent.ACTION_SEND.equals(i.getAction())){
            Uri u=i.getParcelableExtra(Intent.EXTRA_STREAM);if(u!=null)paths.add(u);
        }else if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){
            ArrayList<Uri> list=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if(list!=null)paths.addAll(list);
        }
        if(!paths.isEmpty()&&!Export.busy)new AlertDialog.Builder(this).setTitle("添加到剪辑草稿？")
            .setMessage("导入 "+paths.size()+" 个分享的视频").setNegativeButton("取消",null)
            .setPositiveButton("添加",(d,k)->receive(VIDEO,paths)).show();
    }
    @Override protected void onActivityResult(int kind,int result,Intent data){
        super.onActivityResult(kind,result,data);
        if(data==null||result!=RESULT_OK)return;
        ArrayList<Uri> paths=new ArrayList<>();
        ClipData cd=data.getClipData();
        if(cd!=null)for(int j=0;j<cd.getItemCount();j++)paths.add(cd.getItemAt(j).getUri());
        else if(data.getData()!=null)paths.add(data.getData());
        if(!paths.isEmpty())receive(kind,paths);
    }
    JSONObject importFile(int kind,Uri uri)throws Exception{
        if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("请从文件管理器选择素材");
        String name="素材";
        try(Cursor cur=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cur!=null&&cur.moveToFirst()&&cur.getString(0)!=null)name=cur.getString(0);
        }
        if(kind==SRT&&!name.toLowerCase(Locale.ROOT).endsWith(".srt"))throw new IOException("请选择 SRT 字幕文件");
        File dst=new File(assets,UUID.randomUUID()+(kind==SRT?".srt":kind==VIDEO?".mp4":".audio"));
        boolean ok=false;
        try{
            try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(dst)){
                byte[] buf=new byte[131072];long total=0;
                for(int n;(n=in.read(buf))!=-1;){
                    total+=n;
                    if(kind==SRT&&total>4194304)throw new IOException("字幕超过 4 MB");
                    out.write(buf,0,n);
                }
            }
            JSONObject c=new JSONObject().put("file",dst.getAbsolutePath()).put("name",name);
            if(kind==SRT){
                String text=new String(java.nio.file.Files.readAllBytes(dst.toPath()),"UTF-8");
                if(!text.contains("-->")||text.contains("\uFFFD"))throw new IOException("请使用 UTF-8 格式 SRT 字幕");
            }else{
                MediaMetadataRetriever r=new MediaMetadataRetriever();
                try{
                    r.setDataSource(dst.getAbsolutePath());
                    long length=Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                    if(length<100)throw new IOException("素材太短");
                    if(kind==VIDEO){
                        int w=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                        int h=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                        String rot=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                        if("90".equals(rot)||"270".equals(rot)){int sw=w;w=h;h=sw;}
                        c.put("length",length).put("start",0).put("end",length/1000.).put("speed",1).put("volume",1)
                         .put("shape",w==h?2:w>h?0:Math.abs((double)w/h-.8)<.1?3:1);
                    }else c.put("offset",0).put("volume",kind==VOICE?1:.3);
                }finally{r.release();}
            }
            ok=true;return c;
        }finally{if(!ok)dst.delete();}
    }
    void receive(int kind,ArrayList<Uri> paths){
        if(loading||Export.busy)return;
        loading=true;info.setText("正在导入本地素材…");
        new Thread(()->{
            ArrayList<JSONObject> items=new ArrayList<>();
            String error="";
            for(Uri u:paths)try{items.add(importFile(kind,u));}catch(Exception e){error=e.getMessage();}
            String detail=error;
            ui.post(()->{
                loading=false;
                if(!items.isEmpty()){
                    if(kind==VIDEO){
                        if(clips.isEmpty())shape=items.get(0).optInt("shape");
                        selected=clips.size();clips.addAll(items);load();
                    }else{
                        if(kind==SRT)sub=items.get(0);else layers[kind-VOICE]=items.get(0);
                        refresh();
                    }
                }
                info.setText(items.size()!=paths.size()?"部分导入失败 · "+detail:
                    kind==VIDEO?"已导入 "+items.size()+" 段 · 播放仅预览当前原片":kind==SRT?"字幕按成片时间压入，点击可更换":"点击已选音轨可调节音量和起点");
            });
        },"import").start();
    }
    void confirm(){
        if(clips.isEmpty()){say("请先添加视频");return;}
        for(JSONObject a:layers)if(a!=null&&a.optDouble("offset")>=length()){say("请先调整音轨起点");return;}
        pause();
        String msg=clips.size()+" 段  ·  "+fmt(length())+" 秒  ·  "+shapes[shape]+"  ·  短边 "+side+" px\n"+
            fitLabels[fit]+(layers[0]!=null?"  + 配音":"")+(layers[1]!=null?"  + 音乐":"")+(sub!=null?"  + 字幕":"")+
            "\n\n请核对剪辑点及声音。原声随片段变速，音频不足补静音，超长裁尾。字幕按成片时间压入。\n\n保存到 Movies/修狗剪辑";
        new AlertDialog.Builder(this).setTitle("确认导出").setMessage(msg).setNegativeButton("返回",null)
            .setPositiveButton("开始导出",(d,i)->{try{Export.begin(this,plan());wasBusy=true;}catch(Exception e){say("无法启动导出");}}).show();
    }
    void cancel(){
        new AlertDialog.Builder(this).setTitle("停止本次导出？").setMessage("将保留剪辑草稿。")
            .setNegativeButton("继续导出",null).setPositiveButton("停止",(d,i)->Export.cancel()).show();
    }
    void openLast(boolean share){
        String u=prefs.getString("last",null);
        if(u==null){say("还没有导出的成片");return;}
        Uri uri=Uri.parse(u);
        Intent i=share?new Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM,uri):
                new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"video/mp4");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(share?Intent.createChooser(i,"分享成片"):i);}
        catch(Exception e){say("请在相册或文件管理器中打开成片");}
    }
    Runnable tick=new Runnable(){public void run(){
        if(Export.busy){
            wasBusy=true;progress.setVisibility(View.VISIBLE);progress.setProgress(Export.percent);
            export.setText("停止 "+Export.percent+"%");info.setText(Export.status+" · 可切到后台，勿清理进程");
        }else if(wasBusy){
            wasBusy=false;progress.setVisibility(View.GONE);export.setText("导出 MP4");info.setText(Export.status);
            if(Export.saved!=null)new AlertDialog.Builder(Main.this).setTitle("已保存到相册")
                .setMessage("Movies/修狗剪辑").setPositiveButton("播放成片",(d,k)->openLast(false))
                .setNeutralButton("分享",(d,k)->openLast(true)).setNegativeButton("完成",null).show();
        }
        if(prepared&&current()!=null&&video.isPlaying()){
            position=video.getCurrentPosition();
            if(position>=ms("end")){pause();seek(ms("start"));}
            else{trim.setPosition(position);times();}
        }
        ui.postDelayed(this,Export.busy?300:85);
    }};
    protected void onResume(){super.onResume();ui.post(tick);}
    protected void onPause(){ui.removeCallbacks(tick);pause();super.onPause();}
    protected void onDestroy(){prepared=false;video.stopPlayback();super.onDestroy();}
}
