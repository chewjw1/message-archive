// SMS Backup+ Private 3.13. Apache-2.0.
package sms.backup.plus.service;

import android.graphics.*;
import android.media.*;
import java.io.IOException;

/** Keep a small thumbnail, never an unbounded gallery of decoded payloads. */
final class MediaThumb {
    static final class Buffer extends MediaDataSource {
        private byte[] data;
        Buffer(byte[] bytes){data=bytes;}
        @Override public synchronized long getSize(){return data==null?0:data.length;}
        @Override public synchronized int readAt(long pos,byte[] dst,int start,int size)throws IOException{
            if(data==null||pos<0||size<0||start<0||start>dst.length-size)throw new IOException();
            if(size==0)return 0;
            if(pos>=data.length)return -1;
            int n=Math.min(data.length-(int)pos,size);
            System.arraycopy(data,(int)pos,dst,start,n);return n;
        }
        @Override public synchronized void close(){data=null;}
    }
    static Bitmap reduce(Bitmap source){
        int w=source.getWidth(),h=source.getHeight(),side=Math.max(w,h);
        if(side<=400)return source;
        return Bitmap.createScaledBitmap(source,Math.max(1,w*400/side),Math.max(1,h*400/side),true);
    }
    static Bitmap frame(Letter.File f){
        if(MediaInfo.kind(f.type)==History.PHOTO){
            Bitmap source=AttachmentViewer.thumbnail(f);
            if(source==null)return null;
            Bitmap small=reduce(source);
            if(small!=source)source.recycle();return small;
        }
        if(MediaInfo.kind(f.type)!=History.VIDEO)return null;
        return video(new Buffer(f.bytes));
    }
    static Bitmap video(MediaDataSource b){
        MediaMetadataRetriever m=new MediaMetadataRetriever();
        try{
            m.setDataSource(b);
            return m.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,384,384);
        }catch(Exception e){return null;}
        finally{try{m.release();}catch(Exception ignored){}try{b.close();}catch(IOException ignored){}}
    }
}
