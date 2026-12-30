// SMS Backup+ Private 3.8. The dial shows checked items, never inferred Gmail coverage.
package sms.backup.plus.service;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import sms.backup.plus.R;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;

// These views require the shared theme object and are never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
final class ArchiveArt {
    static final int START=0,READY=1,LIVE=2,PAUSED=3,COMPLETE=4,WAIT=5,ERROR=6,SCAN=7,BREAKDOWN=8;
    static class Mark extends View {
        private final Drawable logo;
        Mark(ArchiveUi u){
            super(u.a);
            logo=u.a.getDrawable(R.drawable.ic_archive_header);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onSizeChanged(int w,int h,int oldWidth,int oldHeight){
            super.onSizeChanged(w,h,oldWidth,oldHeight);
            logo.setBounds(0,0,w,h);
        }
        @Override protected void onDraw(Canvas c){logo.draw(c);}
    }
    static class Dial extends View {
        final ArchiveUi u;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF arc=new RectF(25,25,215,215);
        final ArchiveUi.Icon upload,check,alert;

        final Drawable badge;
        final int[] colors;
        final Typeface numeric=Typeface.create(Typeface.DEFAULT,620,false);
        final Typeface caption=Typeface.create(Typeface.DEFAULT,460,false);
        final float scale;
        int state=-1;
        long done,total;
        long[] mix;
        void breakdown(long[] values){
            if(!Arrays.equals(values,mix)){mix=values.clone();invalidate();}
        }
        String middle="",legend="";
        Dial(ArchiveUi u){
            super(u.a);this.u=u;
            colors=new int[]{u.green,u.accent,u.grey,u.amber};
            badge=u.a.getDrawable(R.drawable.ic_archive_badge);badge.setBounds(44,44,196,196);
            scale=Math.max(1f,Math.min(1.22f,getResources().getConfiguration().fontScale));
            upload=u.icon("cloud",u.blue,28);check=u.icon("check",Color.WHITE,30);
            alert=u.icon("alert",u.day(0xff9a4608,0xffffc167),42);

            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        void set(int state,long n,long t,String middle,String legend){
            if(this.state==state&&n==done&&t==total&&middle.equals(this.middle)&&legend.equals(this.legend))return;
            this.state=state;done=n;total=t;this.middle=middle;this.legend=legend;
            boolean progress=state==LIVE||state==PAUSED||state==WAIT||state==SCAN;
            setImportantForAccessibility(progress||state==BREAKDOWN?IMPORTANT_FOR_ACCESSIBILITY_YES:IMPORTANT_FOR_ACCESSIBILITY_NO);
            setContentDescription(progress&&total>0?ArchiveUi.num(done)+" of "+ArchiveUi.num(total)+" checked, "+legend:(middle+" "+legend).trim());
            invalidate();
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(info);
            if(state!=LIVE&&state!=PAUSED&&state!=WAIT&&state!=SCAN)return;
            info.setClassName(android.widget.ProgressBar.class.getName());
            if(total>0)info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,0,total,Math.max(0,Math.min(done,total))));
        }
        private void drawText(Canvas c,String s,float y,float size,int weight,int color){
            p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(color);p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(weight>500?numeric:caption);size*=scale;p.setTextSize(size);
            float w=p.measureText(s);if(w>153)p.setTextSize(153*size/w);
            c.drawText(s,120,y,p);
        }
        @Override protected void onDraw(Canvas c){
            float size=Math.min(getWidth(),getHeight());
            c.save();c.translate((getWidth()-size)/2f,(getHeight()-size)/2f);c.scale(size/240,size/240);
            if(state==BREAKDOWN&&mix!=null&&total>0){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(11);p.setStrokeCap(Paint.Cap.BUTT);
                float angle=-90;
                for(int i=0;i<4;i++){
                    if(mix[i]<=0)continue;
                    float sweep=360f*mix[i]/total;
                    float gap=sweep<360?Math.min(1.5f,sweep*.25f):0;
                    p.setColor(colors[i]);c.drawArc(arc,angle+gap/2,sweep-gap,false,p);
                    angle+=sweep;
                }
                upload.setBounds(100,42,140,82);upload.draw(c);
                drawText(c,middle,139,middle.length()>6?31:45,620,u.ink);
                drawText(c,legend,169,17,460,u.soft);
            }else if(state==LIVE||state==PAUSED||state==WAIT||state==SCAN){
                float frac=total<=0?0:Math.min(1,Math.max(0,(float)done/total));
                float offset=0,portion=frac;
                boolean searching=state==SCAN&&total<=0;
                if(searching){
                    portion=.22f;
                    if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                        offset=(android.os.SystemClock.uptimeMillis()%1700)*360f/1700;postInvalidateOnAnimation();
                    }
                }
                p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(14);p.setColor(u.track);c.drawOval(arc,p);
                c.save();c.rotate(-90+offset,120,120);
                if(portion>0){
                    p.setColor(state==PAUSED?u.day(0xffaf660b,u.amber):u.blue);
                    c.drawArc(arc,0,360*portion,false,p);p.setShader(null);

                }
                c.restore();
                if(state==PAUSED){p.setColor(u.amber);p.setStrokeWidth(5);c.drawLine(115,62,115,80,p);c.drawLine(125,62,125,80,p);}
                else{upload.setBounds(105,55,135,85);upload.draw(c);}
                drawText(c,middle,137,middle.length()>4?39:53,620,u.ink);
                drawText(c,legend,164,15,460,u.soft);
            }else{
                // The brand is neutral. The result badge appears only for a real outcome.
                p.setShader(null);p.setStyle(Paint.Style.FILL);
                if(u.dark){
                    p.setColor(0xff294266);c.drawRoundRect(42,42,198,198,39,39,p);
                }
                badge.draw(c);
                if(state==COMPLETE||state==ERROR){
                    p.setColor(u.paper);c.drawCircle(184,184,30,p);
                    p.setColor(state==COMPLETE?u.day(0xff007c70,0xff0a8275):u.day(0xffffe9d0,0xff4d320f));
                    c.drawCircle(184,184,25,p);
                    ArchiveUi.Icon result=state==COMPLETE?check:alert;
                    int radius=state==COMPLETE?17:21;
                    result.setBounds(184-radius,184-radius,184+radius,184+radius);result.draw(c);
                }
            }
            c.restore();
        }
    }
    static final class Bar extends View {
        final int[] colors;
        final long[] values;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path clip=new Path();
        final ArchiveUi u;
        Bar(ArchiveUi ui,long[] data){
            super(ui.a);u=ui;values=data.clone();colors=new int[]{u.green,u.accent,u.grey,u.amber};
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c){
            int h=getHeight(),w=getWidth();long total=0;for(long v:values)total+=v;
            clip.reset();clip.addRoundRect(0,0,w,h,h*.36f,h*.36f,Path.Direction.CW);
            c.save();if(getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)c.scale(-1,1,w/2f,h/2f);c.clipPath(clip);c.drawColor(u.track);
            if(total>0){
                long n=0;
                for(int i=0;i<values.length;i++){
                    float x=(float)n/total*w;n+=values[i];float end=(float)n/total*w;
                    if(values[i]==0)continue;
                    paint.setColor(colors[i]);c.drawRect(x,0,end,h,paint);
                    if(h>u.dp(12)&&n<total&&end-x>u.dp(3)){
                        paint.setColor(u.paper);c.drawRect(end-u.dp(2),0,end,h,paint);
                    }
                }
            }
            c.restore();
        }
    }
}
