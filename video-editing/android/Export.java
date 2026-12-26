package cn.spinor.xgedit;

import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.provider.MediaStore;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import java.text.SimpleDateFormat;

public class Export extends Service {
    static volatile boolean busy, canceled;
    static volatile int percent;
    static volatile String status="";
    static volatile Uri saved;
    static volatile String request;
    static void begin(Context ctx,JSONObject plan){
        if(busy)return;
        request=plan.toString();busy=true;canceled=false;percent=0;saved=null;status="正在准备";
        try{ctx.startForegroundService(new Intent(ctx,Export.class));}
        catch(RuntimeException e){busy=false;throw e;}
    }
    static void cancel(){
        canceled=true;
        new Thread(Renderer::cancel).start();
    }
    public IBinder onBind(Intent i){return null;}
    public int onStartCommand(Intent intent,int flags,int id){
        NotificationManager mgr=getSystemService(NotificationManager.class);
        mgr.createNotificationChannel(new NotificationChannel("edit","成片导出",NotificationManager.IMPORTANCE_LOW));
        Notification.Builder n=new Notification.Builder(this,"edit")
            .setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle("修狗剪辑 · 导出中").setContentIntent(PendingIntent.getActivity(this,0,
                new Intent(this,Main.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE));
        startForeground(1,n.setContentText("正在准备").build());
        new Thread(()->{
            File job=new File(getCacheDir(),"render-"+UUID.randomUUID());
            try{
                if(!job.mkdirs())throw new IOException("无法创建临时目录");
                JSONObject plan=new JSONObject(request);
                File out=new File(job,"result.mp4");
                if(canceled)throw new InterruptedIOException();
                Renderer.render(plan,job,out,p->{
                    if(canceled)return;
                    int next=Math.max(1,Math.min(96,p));
                    if(next!=percent){
                        percent=next;status="合成中";
                        mgr.notify(1,n.setProgress(100,next,false).setContentText(next+"%").build());
                    }
                });
                if(canceled)throw new InterruptedIOException();
                percent=98;status="保存到相册";
                String stem=plan.optString("name","修狗剪辑").replaceAll("[^\\p{L}\\p{N}_-]","_");
                if(stem.length()>40)stem=stem.substring(0,40);
                String name=stem+new SimpleDateFormat("_yyyyMMdd_HHmmss",Locale.US).format(new Date())+".mp4";
                saved=publish(out,name);
                getSharedPreferences("edit",0).edit().putString("last",saved.toString()).apply();
                percent=100;status="已保存至 Movies/修狗剪辑";
            }catch(Throwable ex){
                status=canceled?"已取消导出":"导出失败 · "+(ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage());
            }finally{
                clean(job);
                request=null;
                stopForeground(true);stopSelf(id);
                busy=false;
            }
        },"export").start();
        return START_NOT_STICKY;
    }
    static void clean(File file){
        File[] kids=file.listFiles();
        if(kids!=null)for(File kid:kids)clean(kid);
        file.delete();
    }
    Uri publish(File out,String name)throws IOException{
        if(!out.isFile()||out.length()<100)throw new IOException("成片为空");
        ContentResolver r=getContentResolver();
        ContentValues v=new ContentValues();
        v.put("_display_name",name);v.put("mime_type","video/mp4");
        v.put("relative_path","Movies/修狗剪辑");v.put("is_pending",1);
        Uri u=r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,v);
        if(u==null)throw new IOException("无法写入相册");
        boolean ok=false;
        try{
            try(InputStream in=new FileInputStream(out);OutputStream dst=r.openOutputStream(u)){
                byte[] buf=new byte[131072];
                for(int k;(k=in.read(buf))!=-1;){
                    if(canceled)throw new InterruptedIOException();
                    dst.write(buf,0,k);
                }
            }
            v.clear();v.put("is_pending",0);
            if(r.update(u,v,null,null)!=1)throw new IOException("无法发布视频");
            ok=true;
            return u;
        }finally{if(!ok)r.delete(u,null,null);}
    }
}
