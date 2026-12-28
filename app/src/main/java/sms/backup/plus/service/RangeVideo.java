// SMS Backup+ Private 3.14, Apache-2.0.
package sms.backup.plus.service;
import android.media.MediaDataSource;
import java.io.*;
import java.util.*;

/** Random access for MP4 and similar containers. MIME base64 offsets are not
 * media offsets. Accept uniform line wrapping, validate it on each range, and
 * fail closed on unsupported or changing transfers. No video file on disk. */
final class RangeVideo extends MediaDataSource {
    interface Source {
        int length();
        boolean encoded();
        byte[] read(int offset,int count)throws IOException;
    }
    static final int BLOCK=192*1024;
    private final Source wire;
    private final int length;
    private int width,newline;
    private boolean closed;
    private final LinkedHashMap<Integer,byte[]> blocks=new LinkedHashMap<>(4,0.75f,true);
    RangeVideo(Source src)throws IOException{
        wire=src;int size=wire.length();
        if(size<=0||size>64*1024*1024)throw new IOException();
        if(!src.encoded()){length=size;return;}
        byte[] head=src.read(0,Math.min(size,1024));
        int offset=Math.max(0,size-32);
        byte[] tail=head.length==size?head:src.read(offset,size-offset);
        int n=tail.length;
        while(n>0&&(tail[n-1]=='\r'||tail[n-1]=='\n'))n--;
        if(n<2||tail.length-n>2)throw new IOException();
        int trimmed=size-(tail.length-n);
        for(int i=0;i<Math.min(head.length,trimmed);i++){
            if(head[i]=='\r'||head[i]=='\n'){
                width=i;newline=head[i]=='\r'?2:1;
                if(i<4||i%4!=0||newline==2&&(i+1>=head.length||head[i+1]!='\n'))throw new IOException();
                break;
            }
        }
        int chars=trimmed;
        if(width>0){
            int span=width+newline;
            int rem=trimmed%span;
            if(rem==0||rem>width)throw new IOException();
            chars-=trimmed/span*newline;
        }
        if(chars%4!=0||chars==0)throw new IOException();
        int pad=tail[n-1]=='='?(tail[n-2]=='='?2:1):0;
        length=chars/4*3-pad;
        if(length<=0)throw new IOException();
    }
    private int encodedAt(int digit){return width==0?digit:digit+digit/width*newline;}
    private byte[] block(int block)throws IOException{
        byte[] data=blocks.get(block);
        if(data!=null)return data;
        int begin=block*BLOCK,count=Math.min(BLOCK,length-begin);
        if(!wire.encoded())data=wire.read(begin,count);
        else{
            int digit=begin/3*4,chars=((count+2)/3)*4;
            int pos=encodedAt(digit),last=encodedAt(digit+chars-1);
            byte[] raw=wire.read(pos,last-pos+1);
            byte[] clean=new byte[chars];int cursor=0;
            for(int i=0;i<chars;i++){
                if(i>0&&width>0&&(digit+i)%width==0){
                    if(newline==2&&raw[cursor++]!='\r')throw new IOException();
                    if(raw[cursor++]!='\n')throw new IOException();
                }
                clean[i]=raw[cursor++];
            }
            try{data=Base64.getDecoder().decode(clean);}catch(IllegalArgumentException bad){throw new IOException();}
        }
        if(data.length!=count)throw new IOException();
        if(blocks.size()>=4)blocks.remove(blocks.keySet().iterator().next());
        blocks.put(block,data);return data;
    }
    @Override public synchronized int readAt(long pos,byte[] dst,int start,int size)throws IOException{
        if(closed||pos<0||size<0||start<0||start>dst.length-size)throw new IOException();
        if(size==0)return 0;
        if(pos>=length)return -1;
        int index=(int)pos% BLOCK;
        byte[] b=block((int)pos/BLOCK);
        int n=Math.min(size,b.length-index);
        System.arraycopy(b,index,dst,start,n);return n;
    }
    @Override public synchronized long getSize(){return closed?0:length;}
    @Override public synchronized void close(){closed=true;blocks.clear();}
}
