package studio.luma.camera;

import android.content.Context;
import android.graphics.*;
import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;

final class Clip implements AutoCloseable {
    static final int WIDTH=360,HEIGHT=480;
    final File file;private MediaCodec codec;private MediaMuxer mux;
    private MediaRecorder audio;private File sound;
    private int track=-1,frames;private long start;
    private final MediaCodec.BufferInfo packet=new MediaCodec.BufferInfo();
    Clip(Context ctx,boolean mic)throws Exception{
        file=File.createTempFile("clip-",".mp4",ctx.getCacheDir());
        try{
            MediaFormat format=MediaFormat.createVideoFormat("video/avc",WIDTH,HEIGHT);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            format.setInteger(MediaFormat.KEY_BIT_RATE,1400000);format.setInteger(MediaFormat.KEY_FRAME_RATE,12);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
            codec=MediaCodec.createEncoderByType("video/avc");codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();
            mux=new MediaMuxer(file.toString(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            if(mic){
                sound=File.createTempFile("sound-",".m4a",ctx.getCacheDir());audio=new MediaRecorder();
                audio.setAudioSource(MediaRecorder.AudioSource.MIC);audio.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                audio.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);audio.setOutputFile(sound.toString());audio.prepare();audio.start();
            }
            start=System.nanoTime();
        }catch(Exception e){close();file.delete();throw e;}
    }
    void frame(Bitmap bitmap){
        int index=codec.dequeueInputBuffer(15000);if(index<0){drain(false);return;}
        Image img=codec.getInputImage(index);if(img==null)throw new IllegalStateException("YUV input");
        int[] rgb=new int[WIDTH*HEIGHT];bitmap.getPixels(rgb,0,WIDTH,0,0,WIDTH,HEIGHT);
        Image.Plane[] planes=img.getPlanes();ByteBuffer[] buffers=new ByteBuffer[3];
        int[] stride=new int[3],step=new int[3],offset=new int[3];
        for(int i=0;i<3;i++){buffers[i]=planes[i].getBuffer();offset[i]=buffers[i].position();stride[i]=planes[i].getRowStride();step[i]=planes[i].getPixelStride();}
        for(int y=0;y<HEIGHT;y++)for(int x=0;x<WIDTH;x++){
            int p=rgb[y*WIDTH+x],r=Color.red(p),g=Color.green(p),b=Color.blue(p);
            buffers[0].put(offset[0]+y*stride[0]+x*step[0],(byte)(16+((66*r+129*g+25*b+128)>>8)));
            if(((x|y)&1)==0){
                buffers[1].put(offset[1]+(y/2)*stride[1]+(x/2)*step[1],(byte)(128+((-38*r-74*g+112*b+128)>>8)));
                buffers[2].put(offset[2]+(y/2)*stride[2]+(x/2)*step[2],(byte)(128+((112*r-94*g-18*b+128)>>8)));
            }
        }
        codec.queueInputBuffer(index,0,WIDTH*HEIGHT*3/2,(System.nanoTime()-start)/1000,0);frames++;drain(false);
    }
    private void drain(boolean end){
        long limit=System.nanoTime()+3000000000L;
        while(System.nanoTime()<limit){
            int i=codec.dequeueOutputBuffer(packet,end?10000:0);
            if(i==MediaCodec.INFO_TRY_AGAIN_LATER){if(end)continue;return;}
            if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=mux.addTrack(codec.getOutputFormat());mux.start();continue;}
            if(i<0)continue;
            if(packet.size>0&&(packet.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0)mux.writeSampleData(track,codec.getOutputBuffer(i),packet);
            boolean last=(packet.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(i,false);if(last)return;
        }
        if(end)throw new IllegalStateException("Encoder timed out");
    }
    File finish()throws Exception{
        if(audio!=null){audio.stop();audio.release();audio=null;}
        if(frames<2)throw new IOException("Too short");
        int i=codec.dequeueInputBuffer(200000);if(i<0)throw new IOException("Encoder busy");
        codec.queueInputBuffer(i,0,0,(System.nanoTime()-start)/1000,MediaCodec.BUFFER_FLAG_END_OF_STREAM);drain(true);
        mux.stop();mux.release();mux=null;
        if(sound==null)return file;
        File merged=File.createTempFile("movie-",".mp4",file.getParentFile());
        MediaExtractor video=new MediaExtractor(),voice=new MediaExtractor();MediaMuxer output=null;
        try{
            video.setDataSource(file.toString());voice.setDataSource(sound.toString());
            output=new MediaMuxer(merged.toString(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int v=output.addTrack(video.getTrackFormat(0)),a=output.addTrack(voice.getTrackFormat(0));
            output.start();copy(video,output,v);copy(voice,output,a);output.stop();file.delete();return merged;
        }catch(Exception e){merged.delete();throw e;}
        finally{video.release();voice.release();if(output!=null)output.release();}
    }
    private void copy(MediaExtractor src,MediaMuxer out,int track){
        src.selectTrack(0);ByteBuffer buf=ByteBuffer.allocateDirect(2*1024*1024);
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        while(true){buf.clear();int n=src.readSampleData(buf,0);if(n<0)break;
            info.set(0,n,src.getSampleTime(),(src.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
            out.writeSampleData(track,buf,info);src.advance();}
    }
    public void close(){
        if(audio!=null){try{audio.release();}catch(RuntimeException ignored){}audio=null;}
        if(codec!=null){try{codec.release();}catch(RuntimeException ignored){}codec=null;}
        if(mux!=null){try{mux.release();}catch(RuntimeException ignored){}mux=null;}
        if(sound!=null)sound.delete();
    }
}
