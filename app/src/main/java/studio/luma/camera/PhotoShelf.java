package studio.luma.camera;
import android.content.Context;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Private, durable originals. Never silently remove an unsaved photograph. */
final class PhotoShelf {
    final Context app;
    final File dir,draft;
    PhotoShelf(Context app){this(app,new File(app.getFilesDir(),"photos"));}
    PhotoShelf(Context app,File directory){this.app=app;dir=directory;dir.mkdirs();draft=new File(dir,"draft.json");}
    File keep(byte[] data,Uri uri)throws IOException{
        File dest=new File(dir,UUID.randomUUID().toString()+(data!=null?".jpg":".img"));
        AtomicFile atomic=new AtomicFile(dest);FileOutputStream out=null;
        try{
            out=atomic.startWrite();
            if(data!=null)out.write(data);
            else try(InputStream in=app.getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("无法读取原图");
                byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            }
            atomic.finishWrite(out);return dest;
        }catch(IOException e){if(out!=null)atomic.failWrite(out);throw e;}
    }
    void saveDraft(File source,String recipe,long time)throws Exception{
        if(source==null)return;
        JSONObject o=new JSONObject();o.put("file",source.getName());o.put("recipe",recipe);o.put("time",time);
        AtomicFile atomic=new AtomicFile(draft);FileOutputStream out=null;
        try{out=atomic.startWrite();out.write(o.toString().getBytes(StandardCharsets.UTF_8));atomic.finishWrite(out);}
        catch(IOException e){if(out!=null)atomic.failWrite(out);throw e;}
    }
    JSONObject resume()throws Exception{
        return new JSONObject(new String(new AtomicFile(draft).readFully(),StandardCharsets.UTF_8));
    }
    File source(String name)throws IOException{
        File f=new File(dir,name);
        if(!f.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile())||!f.isFile())throw new IOException("原片已不存在");
        return f;
    }
    File[] photos(){
        File[] files=dir.listFiles((p,n)->n.endsWith(".jpg")||n.endsWith(".img"));
        if(files==null)return new File[0];
        Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));return files;
    }
}
