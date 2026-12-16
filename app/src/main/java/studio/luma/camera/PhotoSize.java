package studio.luma.camera;

final class PhotoSize {
    static final long[] LIMITS={8000000L,12000000L,24000000L};
    static final String[] NAMES={"800 万 · 省内存","1200 万 · 标准","2400 万 · 高像素"};
    static int[] decode(int width,int height,long requested,long heap){
        // Reserve room for model inference and preview, plus three RGBA images and processing buffers.
        double budget=Math.max(1000000,Math.min(requested,(heap-64L*1024*1024)/20.0));
        double scale=Math.min(1,Math.sqrt(budget/((double)width*height)));
        return new int[]{Math.max(1,(int)(width*scale)),Math.max(1,(int)(height*scale))};
    }
}
