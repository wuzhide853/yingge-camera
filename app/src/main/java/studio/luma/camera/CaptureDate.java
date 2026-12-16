package studio.luma.camera;
import android.content.*;
import android.media.ExifInterface;
import android.net.Uri;
import java.io.*;
import java.text.*;
import java.util.*;
final class CaptureDate {
    static long read(ContentResolver resolver,Uri uri){
        try(InputStream stream=resolver.openInputStream(uri)){
            ExifInterface exif=new ExifInterface(stream);
            for(String tag:new String[]{"DateTimeOriginal","DateTimeDigitized","DateTime"}){
                String value=exif.getAttribute(tag);if(value==null)continue;
                SimpleDateFormat fmt=new SimpleDateFormat("yyyy:MM:dd HH:mm:ss",Locale.US);
                fmt.setLenient(false);try{return fmt.parse(value).getTime();}catch(ParseException ignored){}
            }
        }catch(IOException|RuntimeException ignored){}
        try(android.database.Cursor c=resolver.query(uri,new String[]{"datetaken"},null,null,null)){
            if(c!=null&&c.moveToFirst())return Math.max(0,c.getLong(0));
        }catch(RuntimeException ignored){}
        return 0;
    }
}
