package studio.luma.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;

/** Optional offline Qwen3-VL process. Only a single requested frame leaves the preview pipeline. */
final class LocalVision {
    private static final String[] NAMES = {"Qwen3VL-2B-Instruct-Q4_K_M.gguf",
            "mmproj-Qwen3VL-2B-Instruct-Q8_0.gguf"};
    private static final String[] DIGESTS = {
            "089d75c52f4b7ffc56ba998ffc50aae89fcafc755f9e7208aacca281dca6c2ae",
            "f9a68fabba69c3b81e153367b2c7521030b0fa8bb0de400c9599c8e6725f9c82"};
    private final Context app;
    private final File models,libs,runner;
    private final long[] verified = {-1,-1};

    LocalVision(Context context){
        app=context.getApplicationContext();
        File external=app.getExternalFilesDir(null);
        models=new File(external==null?app.getFilesDir():external,"qwen3vl");
        libs=new File(app.getApplicationInfo().nativeLibraryDir);
        runner=new File(libs,"libluma-vision.so");
    }

    boolean supported(){return runner.canExecute();}
    private File model(int i){return new File(models,NAMES[i]);}
    boolean installed(){return model(0).isFile()&&model(1).isFile();}

    private static String digest(InputStream in,OutputStream copy)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[262144];
        int bytes;
        long length=0;
        while((bytes=in.read(buffer))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            length+=bytes;
            if(length>1107409952L)throw new IOException("文件超出模型大小");
            sha.update(buffer,0,bytes);
            if(copy!=null)copy.write(buffer,0,bytes);
        }
        return String.format("%064x",new java.math.BigInteger(1,sha.digest()));
    }

    void importModel(Uri uri)throws Exception{
        models.mkdirs();
        File temp=File.createTempFile("import",".part",models);
        try{
            String hash;
            try(InputStream in=app.getContentResolver().openInputStream(uri);
                    OutputStream out=new FileOutputStream(temp)){
                hash=digest(in,out);
            }
            for(int i=0;i<2;i++){
                if(!DIGESTS[i].equals(hash))continue;
                if(!temp.renameTo(model(i)))throw new IOException("写入模型失败");
                verified[i]=model(i).lastModified();
                return;
            }
            throw new IOException("模型校验不匹配，请选指定的 GGUF 文件");
        }finally{temp.delete();}
    }

    String analyze(Bitmap frame,String goal,String focus)throws Exception{
        for(int i=0;i<2;i++){
            File file=model(i);
            if(file.lastModified()==verified[i])continue;
            try(InputStream in=new FileInputStream(file)){
                if(!DIGESTS[i].equals(digest(in,null)))throw new IOException("模型校验失败，请重新导入");
            }
            verified[i]=file.lastModified();
        }
        String prompt=(goal.isEmpty()?"选择画面中最明显的主体。":"拍摄目标："+goal+"。")+focus
                +"你是摄影指导，只写两句简短的中文，总共60字。"
                +"第一句指出主体的位置和旁边最显眼的一件东西。"
                +"第二句说构图时应该突出哪个细节，避开哪件干扰物。画面干净可以建议维持原样。"
                +"不要给移动手机的方向。"
                +"以照片为准，找不到目标就说看不清。不要猜身份、文字或光源。";
        File image=File.createTempFile("frame",".jpg",app.getCacheDir());
        File result=new File(image.getPath()+".out");
        File errors=new File(image.getPath()+".err");
        Process task=null;
        try{
            try(OutputStream out=new FileOutputStream(image)){
                if(!frame.compress(Bitmap.CompressFormat.JPEG,92,out))throw new IOException("无法读取画面");
            }
            ProcessBuilder builder=new ProcessBuilder(runner.getPath(),"-m",model(0).getPath(),
                    "--mmproj",model(1).getPath(),"--image",image.getPath(),"-p",prompt,
                    "-c","2048","-t","4","-n","128","--temp","0.1","--seed","42");
            builder.directory(libs);
            builder.environment().put("LD_LIBRARY_PATH",libs.getPath());
            builder.redirectOutput(result);
            builder.redirectError(errors);
            task=builder.start();
            if(!task.waitFor(90,TimeUnit.SECONDS))throw new IOException("本次分析超时，请稍后重试");
            if(task.exitValue()!=0)throw new IOException("本地模型运行失败 ("+task.exitValue()+")");
            String answer=new String(Files.readAllBytes(result.toPath()),StandardCharsets.UTF_8).trim();
            if(answer.isEmpty()||answer.length()>600)throw new IOException("没有取得可用建议");
            return answer;
        }finally{
            if(task!=null&&task.isAlive())task.destroyForcibly();
            image.delete();result.delete();errors.delete();
        }
    }
}
