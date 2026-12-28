// SMS Backup+ Private 3.14, Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.graphics.Color;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Locale;
import java.util.concurrent.*;

/** Tap-to-play. The only persistent writes by the media browser are small,
 * encrypted thumbnails. This player has its own cancellable read-only session. */
final class Movie implements SurfaceHolder.Callback {
    private final LocalScreen screen;
    private final Threads.Item item;
    private final LetterReader reader;
    private final boolean buffered;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final AlertDialog dialog;
    private final FrameLayout area;
    private final SurfaceView surface;
    private final TextView status;
    private final SeekBar slider;
    private final Button play;
    private MediaDataSource source;
    private MediaPlayer player;
    private volatile boolean closed;
    private boolean failed,started,ready,tracking;
    private byte[] local;
    private final String account;
    Movie(LocalScreen activity,String email,Threads.Item row,byte[] content,boolean full){
        screen=activity;item=row;account=email;local=content;buffered=full||content!=null;
        reader=new LetterReader(screen.getApplicationContext(),email);
        ArchiveUi ui=screen.ui;
        LinearLayout layout=ui.box(null,false);layout.setBackgroundColor(ui.paper);
        area=new FrameLayout(screen);area.setBackgroundColor(Color.BLACK);
        layout.addView(area,new LinearLayout.LayoutParams(-1,Math.max(ui.dp(128),Math.min(ui.dp(345),screen.getResources().getDisplayMetrics().heightPixels/2))));
        surface=new SurfaceView(screen);surface.setSecure(true);surface.getHolder().addCallback(this);
        area.addView(surface,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        LinearLayout controls=ui.box(layout,false);ui.pad(controls,16,12,16,0);
        status=ui.center(controls,buffered?"Preparing video…":"Connecting to Gmail…",14,ui.soft,470);
        slider=new SeekBar(screen);slider.setEnabled(false);slider.setContentDescription("Video position");
        controls.addView(slider,new LinearLayout.LayoutParams(-1,ui.dp(46)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int value,boolean user){if(user&&ready)time(value);}
            public void onStartTrackingTouch(SeekBar b){tracking=true;}
            public void onStopTrackingTouch(SeekBar b){
                tracking=false;
                if(ready)try{player.seekTo(b.getProgress());}catch(Exception e){error();}
            }
        });
        play=ui.button(controls,"Play",true,this::toggle);play.setEnabled(false);
        dialog=new AlertDialog.Builder(screen).setView(layout).setNegativeButton("Close",null).create();
        ConversationActivity.secure(dialog);dialog.setOnDismissListener(d->release());dialog.show();
    }
    @Override public void surfaceCreated(SurfaceHolder holder){
        if(started||closed)return;started=true;
        io.execute(()->{
            try{
                if(closed)return;
                if(local==null){
                    Letter.File phone=reader.local(item,History.VIDEO);
                    if(phone!=null)local=phone.bytes;
                }
                if(buffered&&local==null){
                    Letter l=reader.read(item.id);
                    if(!ConversationActivity.corresponds(item,l))throw new IOException();
                    for(Letter.File f:l.files)if(MediaInfo.kind(f.type)==History.VIDEO){local=f.bytes;break;}
                    if(local==null)throw new IOException();
                }
                source=local!=null?new MediaThumb.Buffer(local):new RangeVideo(reader.part(item,History.VIDEO));
                if(closed)return;
                MediaPlayer p=new MediaPlayer();player=p;
                p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
                p.setOnErrorListener((x,w,e)->{main.post(this::error);return true;});
                p.setOnPreparedListener(x->main.post(()->{
                    if(closed||failed)return;
                    try{
                        fit(x.getVideoWidth(),x.getVideoHeight());ready=true;
                        slider.setMax(Math.max(1,x.getDuration()));slider.setEnabled(x.getDuration()>0);
                        play.setEnabled(true);toggle();
                    }catch(Exception e){error();}
                }));
                p.setOnVideoSizeChangedListener((x,w,h)->main.post(()->fit(w,h)));
                p.setOnCompletionListener(x->main.post(()->{if(!closed&&ready){button("Replay");area.setKeepScreenOn(false);}}));
                p.setDataSource(source);p.setSurface(holder.getSurface());
                if(!closed)p.prepareAsync();
            }catch(Exception e){main.post(this::error);}
        });
    }
    private void fit(int w,int h){
        if(closed||w<=0||h<=0||area.getWidth()<=0||area.getHeight()<=0)return;
        double scale=Math.min((double)area.getWidth()/w,(double)area.getHeight()/h);
        surface.setLayoutParams(new FrameLayout.LayoutParams(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)),Gravity.CENTER));
    }
    private void button(String s){play.setText(s);}
    private static String clock(int ms){return String.format(Locale.US,"%d:%02d",ms/60000,ms/1000%60);}
    private void time(int pos){String line=clock(pos)+" / "+clock(slider.getMax());status.setText(line);}
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!ready||closed)return;
            try{
                int pos=player.getCurrentPosition();
                if(!tracking){time(pos);slider.setProgress(pos);}
                if(player.isPlaying())main.postDelayed(this,500);
            }catch(Exception e){error();}
        }
    };
    private void toggle(){
        if(!ready||closed)return;
        try{
            boolean start=!player.isPlaying();
            if(start)player.start();else player.pause();
            area.setKeepScreenOn(start);button(start?"Pause":"Play");main.removeCallbacks(tick);tick.run();
        }catch(Exception e){error();}
    }
    private void error(){
        if(closed||failed)return;
        ready=false;failed=true;reader.close();
        area.setKeepScreenOn(false);area.setVisibility(View.GONE);slider.setVisibility(View.GONE);
        String s=buffered?"Can’t play this video here. Open the original message for file options.":
            "Streaming is unavailable. You can load the full message temporarily without saving a file.";
        status.setText(s);play.setVisibility(buffered?View.GONE:View.VISIBLE);
        if(!buffered){
            button("Load and play");play.setEnabled(true);
            play.setOnClickListener(v->{if(!closed){dismiss();screen.movie(account,item,null,true);}});
        }
    }
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int w,int h){}
    @Override public void surfaceDestroyed(SurfaceHolder holder){if(!failed)dismiss();}
    void dismiss(){if(!closed){release();dialog.dismiss();}}
    private void release(){
        if(closed)return;
        closed=true;ready=false;main.removeCallbacksAndMessages(null);reader.close();
        surface.getHolder().removeCallback(this);
        io.execute(()->{
            if(player!=null)try{player.release();}catch(Exception ignored){}
            if(source!=null)try{source.close();}catch(Exception ignored){}
            local=null;
        });
        io.shutdown();
    }
}
