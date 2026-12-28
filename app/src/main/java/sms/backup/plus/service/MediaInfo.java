// SMS Backup+ Private 3.13. Apache-2.0.
package sms.backup.plus.service;

import com.sun.mail.imap.protocol.BODYSTRUCTURE;
import java.util.Locale;
import static sms.backup.plus.service.History.*;

/** A container is not an attachment. A photo with a caption is a photo and
 * a video/photo combination belongs to both categories. SMIL is layout. */
final class MediaInfo {
    int bits,photos,videos;
    private boolean text;
    static int kind(String type){
        if(type==null)return FILE;
        String s=type.toLowerCase(Locale.ROOT);
        if(s.equals("application/smil")||s.equals("application/smil+xml"))return 0;
        if(s.startsWith("image/"))return PHOTO;
        if(s.startsWith("video/"))return VIDEO;
        if(s.startsWith("audio/"))return AUDIO;
        return FILE;
    }
    private void add(int kind){
        bits|=kind;
        if(kind==PHOTO)photos++;
        if(kind==VIDEO)videos++;
    }
    static MediaInfo from(Letter l){
        MediaInfo m=new MediaInfo();
        if(!l.complete)return m;
        for(Letter.File f:l.files)m.add(kind(f.type));
        if(m.bits==0&&!l.text.trim().isEmpty())m.bits=TEXT;
        return m;
    }
    static MediaInfo from(BODYSTRUCTURE b){
        MediaInfo m=new MediaInfo();
        if(!m.walk(b,0))return new MediaInfo();
        if(m.bits==0&&m.text)m.bits=TEXT;
        return m;
    }
    private boolean walk(BODYSTRUCTURE b,int depth){
        if(b==null||depth>8||b.type==null||b.subtype==null)return false;
        if(b.isMulti()){
            if(b.bodies==null||b.bodies.length==0)return false;
            for(BODYSTRUCTURE p:b.bodies)if(!walk(p,depth+1))return false;
            return true;
        }
        String type=(b.type+"/"+b.subtype).toLowerCase(Locale.ROOT);
        if(type.equals("text/plain")&&!"attachment".equalsIgnoreCase(b.disposition)
            &&(b.dParams==null||b.dParams.get("filename")==null)&&(b.cParams==null||b.cParams.get("name")==null)){
            text|=b.size>0;
        }else add(kind(type));
        return true;
    }
}
