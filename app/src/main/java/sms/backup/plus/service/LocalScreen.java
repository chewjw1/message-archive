// SMS Backup+ Private 3, Apache-2.0.
package sms.backup.plus.service;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;


abstract class LocalScreen extends Activity {
    // One budget per page. Cached entries never consume it.
    static final class PhotoBatch {
        private volatile int remaining=18*1024*1024;
        // Parallel readers share a single allowance. Never hold the lock across IMAP.
        boolean available(){return remaining>0;}
        synchronized boolean reserve(int size){
            if(size<=0||size>Math.min(remaining,MailPart.PHOTO_LIMIT))return false;
            remaining-=size;return true;
        }
        android.graphics.Bitmap read(LetterReader reader,Threads.Item row)throws Exception{
            Letter.File local=reader.local(row,History.PHOTO);
            if(local!=null)return MediaThumb.frame(local);
            if(remaining<=0)return null;
            MailPart part=reader.part(row,History.PHOTO);
            if(!reserve(part.length()))return null;
            return MediaThumb.frame(part.photo(MailPart.PHOTO_LIMIT));
        }
    }
    android.graphics.Bitmap photo(LetterReader reader,Threads.Item item,PhotoBatch batch)throws Exception{
        if(batch!=null)return batch.read(reader,item);
        return MediaThumb.frame(reader.photo(item));
    }
    PreviewCache thumbnails(String email){return new PreviewCache(this,email);}
    private Movie playing;
    final void movie(String email,Threads.Item row,byte[] bytes,boolean buffer){
        if(isFinishing()||isDestroyed()||email.isEmpty()||!email.equals(Vault.prefs(this).getString("account","")))return;
        stopMovie();
        playing=new Movie(this,email,row,bytes,buffer);
    }
    final void stopMovie(){if(playing!=null){playing.dismiss();playing=null;}}
    @Override protected void onPause(){stopMovie();super.onPause();}
    protected ArchiveUi ui;
    protected int NAVY,TEAL,PALE,MUTED,WHITE,CANVAS;
    protected static final DateTimeFormatter WHEN=DateTimeFormatter.ofPattern("MMM d, yyyy  ·  h:mm a",Locale.US);
    protected final ExecutorService loader=Executors.newSingleThreadExecutor();
    protected LinearLayout root;
    protected ScrollView scroll;
    protected int px(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    protected GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(px(radius));return d;
    }
    protected LinearLayout card(int color){
        ui.line(root);
        LinearLayout b=ui.box(root,false);ui.pad(b,0,17,0,15);return b;
    }
    protected TextView label(LinearLayout b,String text,int size,int color,boolean bold){
        TextView t=ui.text(b,text,size,color,bold?570:420);ui.pad(t,0,0,0,6);return t;
    }
    protected Button action(LinearLayout b,String text,boolean primary,Runnable task){
        Button v=ui.button(b,text,primary,task);
        if(!primary&&text.contains("\n")){
            v.setBackground(ui.touch(WHITE,8));v.setTextColor(NAVY);v.setTextSize(15);ArchiveUi.type(v,470);
            v.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,ui.icon("next",MUTED,18),null);
            v.setCompoundDrawablePadding(px(10));ui.pad(v,0,10,0,10);
            ((LinearLayout.LayoutParams)v.getLayoutParams()).topMargin=0;
            ui.line(b);
        }
        return v;
    }
    protected EditText field(LinearLayout b,String title,String description,String value,int id){
        label(b,title,18,NAVY,true);label(b,description,14,MUTED,false);
        EditText e=new EditText(this);e.setSaveEnabled(false);e.setHint("One per line");e.setContentDescription(title);e.setTextSize(16);
        e.setTextColor(NAVY);e.setHintTextColor(MUTED);e.setBackground(bg(CANVAS,10));e.setMinLines(2);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16000)});
        e.setPadding(px(11),px(10),px(11),px(10));e.setText(value);e.setId(id);b.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;
    }
    final void protectMessages(boolean visible){
        if(visible)getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    protected ScrollView makeScroll(){return new ScrollView(this);}
    protected void mount(){setContentView(scroll);}
    @Override public void onCreate(Bundle state){
        ui=new ArchiveUi(this);if(ui.dark)setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(state);
        NAVY=ui.ink;TEAL=ui.blue;PALE=ui.tint;MUTED=ui.soft;WHITE=ui.paper;CANVAS=ui.surface;
        ui.systemBars();
        scroll=makeScroll();scroll.setBackgroundColor(ui.paper);scroll.setFillViewport(true);ui.insets(scroll);
        root=ui.box(null,false);ui.pad(root,22,8,22,24);
        root.setFocusableInTouchMode(true);scroll.addView(root);mount();
    }
    protected void banner(String title,String subtitle){
        ui.subhead(root,title,this::finish);
        TextView t=ui.text(root,subtitle,15,MUTED,410);ui.pad(t,0,2,0,18);
    }
    protected void note(String t){Toast.makeText(this,t,Toast.LENGTH_SHORT).show();}
    @Override protected void onDestroy(){if(!loader.isShutdown())loader.shutdownNow();super.onDestroy();}
}
