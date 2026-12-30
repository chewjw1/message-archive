// SMS Backup+ Private. Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.widget.*;
import java.io.OutputStream;
import java.util.*;

/** Only the most recently selected MMS is held, in memory. Never launch an
 * external viewer or export an attachment without a separate file choice. */
final class AttachmentViewer {
    private final ConversationActivity a;
    private static final int CREATE=3714;
    private volatile Letter selected;
    private Letter.File saving;
    private AlertDialog popup;
    AttachmentViewer(ConversationActivity a){this.a=a;}
    void hold(Letter l){selected=l;}
    Letter get(String id){Letter l=selected;return l!=null&&l.id.equals(id)?l:null;}
    void pause(){selected=null;dismiss();}
    void dismiss(){if(popup!=null)popup.dismiss();popup=null;selected=null;}
    String[] names(Letter l){
        String[] names=new String[l.files.size()];
        for(int i=0;i<names.length;i++){
            Letter.File f=l.files.get(i);
            String kind=f.type.startsWith("image/")?"Photo":f.type.startsWith("audio/")?"Audio":f.type.startsWith("video/")?"Video":"File";
            names[i]=kind+(names.length>1?" "+(i+1):"")+"  ·  "+size(f);
        }
        return names;
    }
    private String size(Letter.File f){return android.text.format.Formatter.formatShortFileSize(a,f.bytes.length);}
    static Bitmap decode(Letter.File f){return decode(f,1600);}
    static Bitmap thumbnail(Letter.File f){return decode(f,800);}
    private static Bitmap decode(Letter.File f,int edge){
        if(!f.type.startsWith("image/"))return null;
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        try{
            BitmapFactory.decodeByteArray(f.bytes,0,f.bytes.length,o);
            if(o.outWidth<=0||o.outHeight<=0||o.outWidth>32768||o.outHeight>32768||
                (long)o.outWidth*o.outHeight>100000000)return null;
            o.inSampleSize=1;
            while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>edge)o.inSampleSize*=2;
            o.inJustDecodeBounds=false;return BitmapFactory.decodeByteArray(f.bytes,0,f.bytes.length,o);
        }catch(RuntimeException badImage){return null;}
    }
    void loading(){
        if(popup!=null)popup.dismiss();
        popup=new AlertDialog.Builder(a).setMessage("Opening attachment…").setNegativeButton("Cancel",null).create();
        ConversationActivity.secure(popup);popup.show();
    }
    void show(Letter.File f,Bitmap bmp){show(f,bmp,null);}
    void show(Letter.File f,Bitmap bmp,Runnable play){
        if(popup==null||!popup.isShowing())return;
        dismiss();
        String title=NameBook.clean(f.name);if(title.isEmpty())title="Attachment";
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(title);
        if(bmp!=null){
            ImageView image=new ImageView(a);image.setContentDescription(title);image.setImageBitmap(bmp);
            image.setAdjustViewBounds(true);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setMaxHeight((int)(a.getResources().getDisplayMetrics().heightPixels*.6));b.setView(image);
        }else if(play!=null)b.setMessage(f.type+"   ·   "+size(f)).setNeutralButton("Play",(d,i)->play.run());
        else b.setMessage(f.type+"   ·   "+size(f)+"\nSave a copy to open it in another app.");
        popup=b.setNegativeButton("Close",null).setPositiveButton("Save a copy",(d,i)->{
            try{
                saving=f;
                String name=NameBook.clean(f.name).replaceAll("[^a-zA-Z0-9 _.-]","_");
                if(name.startsWith(".")||name.isEmpty()||name.length()>120)name="attachment";
                a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,name),CREATE);
            }catch(RuntimeException e){saving=null;a.note("No file picker available.");}
        }).create();
        ConversationActivity.secure(popup);popup.show();
    }
    void save(int request,int result,Intent intent){
        if(request!=CREATE)return;
        Letter.File f=saving;saving=null;
        if(result!=Activity.RESULT_OK||intent==null||intent.getData()==null)return;
        if(f==null){a.note("Open the attachment again to save it.");return;}
        Uri target=intent.getData();
        if(!"content".equals(target.getScheme()))return;
        a.loader.execute(()->{
            try(OutputStream out=a.getContentResolver().openOutputStream(target,"w")){
                if(out==null)throw new java.io.IOException();
                out.write(f.bytes);
            }catch(Exception e){a.runOnUiThread(()->a.note("Couldn’t save this copy."));return;}
            a.runOnUiThread(()->a.note("Copy saved."));
        });
    }
}
