// SMS Backup+ Private 3.19. Apache-2.0.
package sms.backup.plus.service;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import sms.backup.plus.mail.DataType;
import java.io.*;
import java.util.*;

/** Read-only optimization for this writer's MMS. No match by phone number, row ID
 * or date alone. Legacy mail, collisions and edited MMS stay on the Gmail path. */
final class LocalMedia {
    static final int LIMIT=8<<20;
    static boolean eligible(Threads.Item row){
        return "MMS".equals(row.kind)&&row.ms>0&&row.ms%1000==0&&row.key!=null&&
            row.key.matches("[0-9a-f]{64}")&&row.detail!=null&&
            (row.detail.startsWith("Received")||row.detail.startsWith("Sent"));
    }
    private static boolean granted(Context c){
        return c.checkSelfPermission(android.Manifest.permission.READ_SMS)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    // One bounded MIME snapshot across gallery lanes, uploads and maintenance.
    static Letter.File find(Context c,String account,Threads.Item row,int bit){
        Letter message=snapshot(c,account,row);
        if(message!=null)for(Letter.File f:message.files)if(MediaInfo.kind(f.type)==bit)return f;
        return null;
    }
    static synchronized Letter snapshot(Context c,String account,Threads.Item row){
        if(!eligible(row)||!granted(c)||!room())return null;
        try{
            Device device=new Device(c,account);
            try(Cursor r=device.rows(DataType.MMS,row.ms,row.ms)){
                if(r.getCount()!=1||!r.moveToFirst()||r.getLong(r.getColumnIndexOrThrow("date"))!=row.ms/1000)return null;
                Device.Capture snapshot=new Device.Capture();
                Device.Prepared p=device.capture(r,row.ms,snapshot);
                if(p==null||!row.key.equals(p.stamp.key)||!granted(c))return null;
                Letter m=Letter.parse(row.id,snapshot.take());
                return granted(c)&&m.complete&&m.bodyVerified&&m.rolesVerified&&m.directionKnown&&
                    ConversationActivity.corresponds(row,m)?m:null;
            }
        }catch(Exception ignored){return null;}
    }
    static boolean room(){
        Runtime r=Runtime.getRuntime();
        return r.maxMemory()-(r.totalMemory()-r.freeMemory())>40L*1024*1024;
    }
    static synchronized Bitmap staged(File source,Match.Stamp stamp){
        if(!"MMS".equals(stamp.kind)||source==null||!room())return null;
        long size=source.length();
        if(size<=0||size>LIMIT)return null;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(source)))){
            byte[] bytes=new byte[(int)size];in.readFully(bytes);
            if(in.read()!=-1)return null;
            Letter m=Letter.staged(bytes);
            if(!m.complete||!m.bodyVerified||!m.rolesVerified||!stamp.key.equals(m.header.key)||
                !stamp.kind.equals(m.header.kind)||stamp.ms!=m.header.ms)return null;
            for(Letter.File f:m.files)if(MediaInfo.kind(f.type)==History.PHOTO)return MediaThumb.frame(f);
        }catch(Exception ignored){/* The confirmed upload never depends on a thumbnail. */}
        return null;
    }
}
