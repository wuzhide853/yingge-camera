package studio.luma.camera;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.util.AtomicFile;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Device-only regression checks. Writes only a temporary private shelf and cache JPEG. */
public class PhotoWorkflowCheck extends Instrumentation {
    Studio s;PhotoShelf shelf,originalShelf;File exported;
    Set<String> before=new HashSet<>();byte[] previousDraft;boolean oldQuick;
    String phase;
    public void onCreate(Bundle args){super.onCreate(args);phase=args.getString("phase");start();}
    void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    void idle()throws Exception{s.worker.submit(()->{}).get(20,TimeUnit.SECONDS);waitForIdleSync();}
    void await(BooleanSupplier condition)throws Exception{
        long until=android.os.SystemClock.uptimeMillis()+15000;
        boolean[] done={false};
        while(!done[0]&&android.os.SystemClock.uptimeMillis()<until){runOnMainSync(()->done[0]=condition.getAsBoolean());if(!done[0])Thread.sleep(100);}
        check(done[0],"Timed out waiting for UI");
    }
    public void onStart(){
        if(phase!=null){devicePhase();return;}
        Bundle report=new Bundle();int result=0;
        try{
            s=(Studio)startActivitySync(new Intent(getTargetContext(),Studio.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            originalShelf=s.photoShelf;oldQuick=s.quickCapture;
            shelf=new PhotoShelf(s,new File(s.getCacheDir(),"workflow-"+UUID.randomUUID()));
            runOnMainSync(()->s.photoShelf=shelf);
            for(File f:shelf.photos())before.add(f.getName());
            if(shelf.draft.isFile())previousDraft=new AtomicFile(shelf.draft).readFully();
            Bitmap fixture=Bitmap.createBitmap(640,480,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(fixture);canvas.drawColor(Color.rgb(80,125,155));
            Paint p=new Paint();p.setColor(Color.rgb(230,180,110));canvas.drawRect(200,100,460,410,p);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();fixture.compress(Bitmap.CompressFormat.JPEG,95,bytes);fixture.recycle();
            byte[] jpeg=bytes.toByteArray();
            runOnMainSync(()->{s.coach=false;s.quickCapture=true;s.shot(jpeg);});
            idle();await(()->!s.loading);
            check(s.live,"Quick shot left viewfinder");
            File retained=null;
            for(File f:shelf.photos())if(!before.contains(f.getName())){check(retained==null,"Duplicate quick original");retained=f;}
            check(retained!=null,"Original missing");
            check(Arrays.equals(jpeg,Files.readAllBytes(retained.toPath())),"Original bytes altered");
            final File original=retained;
            runOnMainSync(()->s.decode(Uri.fromFile(original),null,false));
            await(()->!s.loading&&!s.live&&s.small!=null);
            runOnMainSync(()->{s.selected=s.turns=s.aspect=s.stamp=0;s.photoCrop=s.initialCrop=null;Arrays.fill(s.adjust,0);s.strength=100;s.applyLook();});
            String[] states=new String[2];
            runOnMainSync(()->states[0]=EditState.read(s));
            runOnMainSync(()->{s.turns=1;s.aspect=1;s.stamp=1;s.photoCrop=new RectF(.1f,.1f,.9f,.9f);s.initialCrop=new RectF(s.photoCrop);s.applyLook();states[1]=EditState.read(s);});
            runOnMainSync(()->{s.stepHistory(false);check(states[0].equals(EditState.read(s)),"Undo recipe mismatch");s.stepHistory(true);check(states[1].equals(EditState.read(s)),"Redo recipe mismatch");});
            idle();
            check(shelf.resume().getString("recipe").equals(states[1]),"Draft not flushed");
            runOnMainSync(()->{s.finishEdit();s.resumeDraft();});
            await(()->!s.loading&&!s.live&&s.small!=null);
            runOnMainSync(()->check(states[1].equals(EditState.read(s)),"Draft resume mismatch"));
            // 512x384 crop, rotated, square ->384x384, white border ->400x434.
            runOnMainSync(()->check(s.sizeNote.getText().toString().contains("400 × 434"),"Predicted size mismatch"));
            exported=new File(s.getCacheDir(),"workflow-check-"+UUID.randomUUID()+".jpg");
            runOnMainSync(()->s.writePhoto(Uri.fromFile(exported),false,false));
            idle();await(()->!s.saving);
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(exported.getPath(),bounds);
            check(bounds.outWidth==400&&bounds.outHeight==434,"Export size mismatch");
            runOnMainSync(()->check(s.sizeNote.getText().toString().startsWith("已保存 400 × 434"),"Actual size missing"));
            PostPhoto[] analysis=new PostPhoto[1];String[] prior={null};
            runOnMainSync(()->{prior[0]=EditState.read(s);analysis[0]=new PostPhoto(s,"突出主体");s.postPhoto=analysis[0];analysis[0].start();});
            await(()->analysis[0].actions.getChildCount()>=4);
            runOnMainSync(()->{check(prior[0].equals(EditState.read(s)),"Analysis silently edited photo");analysis[0].actions.getChildAt(0).performClick();});
            runOnMainSync(()->check(s.photoCrop!=null&&s.initialCrop!=null,"Explicit crop not adopted"));
            report.putString("checks","byte-exact quick original; viewfinder retained; undo/redo; draft reload; predicted/export dimensions; explicit post-analysis adoption");
            report.putString("limits","Synthetic input only; does not verify camera hardware or force-stop recovery");result=-1;
        }catch(Throwable e){report.putString("error",e.toString());}
        finally{
            if(shelf!=null){
                try{
                    runOnMainSync(()->{s.closeAnalysis();s.editingSource=null;s.quickCapture=oldQuick;});idle();
                    for(File f:shelf.photos())if(!before.contains(f.getName()))Files.deleteIfExists(f.toPath());
                    AtomicFile draft=new AtomicFile(shelf.draft);
                    if(previousDraft==null)draft.delete();else{FileOutputStream stream=draft.startWrite();stream.write(previousDraft);draft.finishWrite(stream);}
                    if(exported!=null)Files.deleteIfExists(exported.toPath());
                    Files.deleteIfExists(shelf.dir.toPath());
                    runOnMainSync(()->{s.photoShelf=originalShelf;s.finishEdit();});
                }catch(Throwable e){report.putString("cleanup",e.toString());result=0;}
            }
        }
        finish(result,report);
    }
    void devicePhase(){
        Bundle out=new Bundle();int result=0;
        try{
            s=(Studio)startActivitySync(new Intent(getTargetContext(),Studio.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            originalShelf=s.photoShelf;oldQuick=s.quickCapture;
            File folder=new File(s.getCacheDir(),"photo-device-regression");
            if(phase.equals("camera"))check(!folder.exists(),"Previous temporary test must be cleaned first");
            shelf=new PhotoShelf(s,folder);File recipe=new File(folder,"expected.json");
            runOnMainSync(()->{s.photoShelf=shelf;s.coach=false;s.timer=0;s.quickCapture=true;s.getWindow().addFlags(128);});
            if(phase.equals("camera")){
                await(()->s.lens.session!=null&&s.texture.isAvailable());Thread.sleep(700);
                runOnMainSync(()->s.snap());
                await(()->!s.loading&&!s.lens.busy&&shelf.photos().length==1);
                check(s.live,"Real quick capture left viewfinder");
                File raw=shelf.photos()[0];
                runOnMainSync(()->s.decode(Uri.fromFile(raw),null,false));
                await(()->!s.loading&&!s.live&&s.small!=null);
                runOnMainSync(()->{s.selected=1;s.strength=35;s.turns=1;s.aspect=1;s.stamp=1;s.photoCrop=new RectF(.1f,.1f,.9f,.9f);s.initialCrop=new RectF(s.photoCrop);Arrays.fill(s.adjust,0);s.applyLook();});
                idle();Files.write(recipe.toPath(),shelf.resume().getString("recipe").getBytes("UTF-8"));
                out.putString("capture",s.captureWidth+"x"+s.captureHeight+"; quick capture stayed live; draft flushed");
            }else if(phase.equals("resume")){
                check(recipe.isFile(),"Missing first-phase recipe");
                String expected=new String(Files.readAllBytes(recipe.toPath()),"UTF-8");
                runOnMainSync(()->s.resumeDraft());await(()->!s.loading&&!s.live&&s.small!=null);
                runOnMainSync(()->check(expected.equals(EditState.read(s)),"Cross-process draft differs"));
                String[] dimensions={null};runOnMainSync(()->dimensions[0]=s.sizeNote.getText().toString().split(" · ")[0].replace("预计 ",""));
                File output=new File(folder,"export.tmp");runOnMainSync(()->s.writePhoto(Uri.fromFile(output),false,false));
                idle();await(()->!s.saving);
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(output.getPath(),bounds);
                check(dimensions[0].equals(bounds.outWidth+" × "+bounds.outHeight),"Real export size differs");
                out.putString("recovery","Cross-process recipe matches; export "+dimensions[0]);
            }else if(phase.equals("cleanup")){
                runOnMainSync(()->{s.editingSource=null;s.photoShelf=originalShelf;s.quickCapture=oldQuick;});idle();
                for(File file:folder.listFiles())check(file.delete(),"Temporary file cleanup failed");
                check(folder.delete(),"Temporary folder cleanup failed");out.putString("cleanup","Only isolated test cache removed");
            }else throw new AssertionError("Unknown phase");
            if(!phase.equals("cleanup")){await(()->s.shown!=null);Thread.sleep(10000);}
            result=-1;
        }catch(Throwable e){out.putString("error",e.toString());}
        finish(result,out);
    }
}
