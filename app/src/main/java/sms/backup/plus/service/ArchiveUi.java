// SMS Backup+ Private 3.8. Native controls, icons and day/night palette. Apache-2.0.
package sms.backup.plus.service;

import android.app.Activity;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import androidx.core.graphics.PathParser;
import java.util.*;

final class ArchiveUi {
    final Activity a;
    final boolean dark;
    final int paper,ink,soft,rule,blue,tint,surface,accent,green,amber,grey,button,track;
    ArchiveUi(Activity a){
        this.a=a;
        dark=(a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        paper=day(0xfffdfdff,0xff101216);ink=day(0xff121b2e,0xfff0f3fa);soft=day(0xff56647a,0xffa8b2c4);
        rule=day(0xffe2e7ef,0xff2c323c);blue=day(0xff2354dc,0xffa0b8ff);tint=day(0xffeaf0ff,0xff1e2d50);
        surface=day(0xfff2f5fa,0xff1b1f26);accent=day(0xff2a5cef,0xff799eff);green=day(0xff109880,0xff47d5b2);
        amber=day(0xffdc8916,0xffffb75b);grey=day(0xffa3b1c6,0xff75859e);
        button=day(0xff2253df,0xff345ee0);track=day(0xffe5eaf4,0xff2a3240);
    }
    int day(int d,int n){return dark?n:d;}
    int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    static String num(long n){return String.format(Locale.US,"%,d",n);}
    void systemBars(){
        a.getWindow().setStatusBarColor(paper);a.getWindow().setNavigationBarColor(paper);
        a.getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    void insets(View v){
        v.setOnApplyWindowInsetsListener((view,in)->{
            view.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),
                in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());return in;
        });
    }
    static GradientDrawable fill(int color,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(r);return d;
    }
    Drawable touch(int color,int radius){
        return new RippleDrawable(ColorStateList.valueOf(day(0x1f1e418e,0x2b96aeff)),fill(color,dp(radius)),fill(Color.WHITE,dp(radius)));
    }
    LinearLayout box(LinearLayout parent,boolean across){
        LinearLayout b=new LinearLayout(a);b.setOrientation(across?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(across)b.setGravity(Gravity.CENTER_VERTICAL);
        if(parent!=null)parent.addView(b,new LinearLayout.LayoutParams(-1,-2));
        return b;
    }
    void pad(View v,int l,int t,int r,int b){v.setPaddingRelative(dp(l),dp(t),dp(r),dp(b));}
    boolean largeText(){
        Configuration config=a.getResources().getConfiguration();
        return config.screenWidthDp/config.fontScale<310||config.fontScale>1.32f;
    }
    void space(LinearLayout p,int height){p.addView(new Space(a),new LinearLayout.LayoutParams(-1,dp(height)));}
    void line(LinearLayout p){
        View v=new View(a);v.setBackgroundColor(rule);p.addView(v,new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)/2)));
    }
    void weight(View v){v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));}
    static void type(TextView v,int weight){
        v.setTypeface(Typeface.create(Typeface.create("sans-serif",Typeface.NORMAL),weight,false));
        v.setIncludeFontPadding(false);
    }
    TextView text(LinearLayout parent,String s,int size,int color,int weight){
        TextView v=new TextView(a);v.setTextSize(size);v.setTextColor(color);type(v,weight);
        if(size>=23)v.setLetterSpacing(-.025f);
        v.setLineSpacing(dp(2),1);v.setText(s);parent.addView(v,new LinearLayout.LayoutParams(-1,-2));return v;
    }
    TextView center(LinearLayout parent,String s,int size,int color,int weight){
        TextView t=text(parent,s,size,color,weight);t.setGravity(Gravity.CENTER);return t;
    }
    TextView section(LinearLayout p,String s){
        TextView t=text(p,s,14,soft,550);t.setAccessibilityHeading(true);pad(t,0,15,0,6);return t;
    }
    Button button(LinearLayout p,String s,boolean primary,Runnable run){
        Button b=new Button(a);b.setText(s);b.setTextSize(16);type(b,570);b.setAllCaps(false);
        b.setTextColor(primary?Color.WHITE:blue);b.setBackground(touch(primary?button:tint,15));
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(52));b.setMinimumHeight(dp(52));
        b.setCompoundDrawablePadding(dp(8));b.setOnClickListener(v->run.run());pad(b,12,12,12,12);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(10);p.addView(b,lp);return b;
    }
    void left(Button b,String shape,int color){
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(shape,color,21),null,null,null);
    }
    Button iconButton(LinearLayout p,String name,String shape,Runnable run){
        Button b=button(p,"",false,run);b.setContentDescription(name);b.setBackground(touch(Color.TRANSPARENT,24));
        b.setCompoundDrawablePadding(0);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));pad(b,12,12,12,12);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(shape,ink,24),null,null,null);
        return b;
    }
    Button row(LinearLayout p,String s,String shape,Runnable run){
        Button b=button(p,s,false,run);b.setBackground(touch(Color.TRANSPARENT,10));b.setTextColor(ink);
        type(b,470);b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(icon(shape,soft,22),null,icon("next",soft,18),null);
        b.setCompoundDrawablePadding(dp(14));pad(b,1,14,1,14);
        b.setMinHeight(dp(55));b.setMinimumHeight(dp(55));
        ((LinearLayout.LayoutParams)b.getLayoutParams()).topMargin=0;
        return b;
    }
    void heading(LinearLayout p,String title){
        TextView t=text(p,title,31,ink,630);t.setAccessibilityHeading(true);pad(t,0,15,0,10);
    }
    void subhead(LinearLayout p,String title,Runnable back){
        LinearLayout row=box(p,true);pad(row,0,3,0,8);
        Button b=iconButton(row,"Back","back",back);
        ((LinearLayout.LayoutParams)b.getLayoutParams()).setMarginStart(-dp(10));
        TextView t=text(row,title,23,ink,600);t.setAccessibilityHeading(true);weight(t);pad(t,3,9,0,9);
    }
    // Single 24-unit grid for all symbols, including the mark on the status dial.
    static String path(String name){
        switch(name){
            case "coffee":return "M3 8h13v6a5 5 0 0 1-5 5H8a5 5 0 0 1-5-5V8Z M16 9h2.5a3 3 0 0 1 0 6H16 M2 22h18 M6 2v2M10 2v2M14 2v2";
            case "outside":return "M14 3h7v7M21 3 11 13 M10 5H4v15h15v-6";
            case "cloud":return "M6.6 18.5H6a4.6 4.6 0 0 1-.8-9.1A7.1 7.1 0 0 1 19 8.5a5.1 5.1 0 0 1-1.1 10h-.6 M12 21V10.7 M8.4 14.3l3.6-3.6 3.6 3.6";
            case "review":return "M5 20v-7 M12 20V4 M19 20V9";
            case "gear":return "M10 2h4l.6 2.7 2 1.1 2.6-.8 2 3.5-2 1.9v2.9l2 2-2 3.5-2.7-.8-1.9 1.1L14 22h-4l-.6-2.9-1.9-1.1-2.7.8-2-3.5 2-2v-2.9l-2-1.9 2-3.5 2.6.8 2-1.1Z M15.5 12a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0";
            case "help":return "M21.4 12a9.4 9.4 0 1 1-18.8 0 9.4 9.4 0 1 1 18.8 0 M9.25 9a2.8 2.8 0 1 1 4.5 2.3Q12 12.3 12 14 M12 17v.15";
            case "refresh":return "M20.5 10A8.6 8.6 0 0 0 5 6.9L3.5 9 M3.5 4v5h5 M3.5 14A8.6 8.6 0 0 0 19 17.1l1.5-2.1 M20.5 20v-5h-5";
            case "gallery":return "M8.8 3.2H18a2.8 2.8 0 0 1 2.8 2.8v9.2A2.8 2.8 0 0 1 18 18H8.8A2.8 2.8 0 0 1 6 15.2V6a2.8 2.8 0 0 1 2.8-2.8 M6.2 14l4.2-4.3 3.4 3.5 2.4-2.4 4.4 4.4 M15.8 7.2h.1 M2.7 7.8v9A4.5 4.5 0 0 0 7.2 21.3h9";
            case "people":return "M12.5 8a3.6 3.6 0 1 1-7.2 0 3.6 3.6 0 1 1 7.2 0 M2 19v-1q0-4 6.9-4t6.9 4v1 M16 4.7a3.5 3.5 0 0 1 0 6.6 M18.5 14.4q3.5.8 3.5 3.6v1";
            case "history":return "M3.5 10A8.8 8.8 0 1 1 4 16 M3 5v5h5 M12 7.5V12l3.4 2";
            case "pause":return "M8 5v14 M16 5v14";
            case "play":return "M6.5 4.5v15L19 12Z";
            case "x":return "M6 6l12 12M6 18L18 6";
            case "down":return "M5 9l7 7 7-7";
            case "up":return "M5 15l7-7 7 7";
            case "next":return "M9 5l7 7-7 7";
            case "back":return "M20 12H4m7-7-7 7 7 7";
            case "check":return "M4.5 12.3l5 5L20 6.8";
            case "message":return "M6 3.6h12A3 3 0 0 1 21 6.6v8a3 3 0 0 1-3 3h-8L4 21v-3.7a3 3 0 0 1-1-2.7v-8a3 3 0 0 1 3-3 M7.5 8.5h9m-9 4h6";
            case "photo":return "M6 4h12q3 0 3 3v10q0 3-3 3H6q-3 0-3-3V7q0-3 3-3Z M3 16l5-5 4 4 3-3 6 6 M16 8a1 1 0 1 1-2 0 1 1 0 1 1 2 0";
            case "sources":return "M12 2 2 7l10 5 10-5Z M2 12l10 5 10-5M2 17l10 5 10-5";
            case "calendar":return "M6 5h12q3 0 3 3v10q0 3-3 3H6q-3 0-3-3V8q0-3 3-3ZM3 10h18 M8 3v4 M16 3v4 M8 15h3";
            case "mail":return "M5 4.5h14q3 0 3 3v9q0 3-3 3H5q-3 0-3-3v-9q0-3 3-3Z M3 6.5l9 7 9-7";
            case "filter":return "M3 7h5m4 0h9M3 17h9m4 0h5 M12 7a2.5 2.5 0 1 0-5 0 2.5 2.5 0 1 0 5 0 M17 17a2.5 2.5 0 1 0-5 0 2.5 2.5 0 1 0 5 0";
            case "contact":return "M16 7.8a4 4 0 1 1-8 0 4 4 0 1 1 8 0 M4.5 20v-1q0-4.5 7.5-4.5t7.5 4.5v1";
            case "index":return "M3 4h18v5H3Z M4.5 9v11h15V9 M10 13h4";
            case "signal":return "M12 12v.1 M8.4 8.3a5.2 5.2 0 0 0 0 7.4 M15.6 8.3a5.2 5.2 0 0 1 0 7.4 M5.3 5.2a9.5 9.5 0 0 0 0 13.6 M18.7 5.2a9.5 9.5 0 0 1 0 13.6";
            case "report":return "M6 2.5h8l5 5V20q0 1.5-1.5 1.5h-11Q5 21.5 5 20V4q0-1.5 1-1.5 M14 3v5h5M9 12h6M9 16h4";
            case "exclude":return "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M5.8 5.8l12.4 12.4";
            case "clock":return "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0 M12 7v5l3 2";
            case "alert":return "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0 M12 7v6M12 16.6v.1";
            case "search":return "M17.5 10.3a7.2 7.2 0 1 1-14.4 0 7.2 7.2 0 1 1 14.4 0 M15.5 15.4l5 5";
            case "wifi":return "M2 8.4q10-9 20 0M5.5 12q6.5-6 13 0 M9 15.5q3-2.7 6 0 M12 19v.1";
            default:throw new IllegalArgumentException(name);
        }
    }
    Icon icon(String name,int color,int dp){return new Icon(name,color,dp(dp));}
    static final class Icon extends Drawable {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path;
        final boolean directional;
        final int size;
        Icon(String name,int color,int size){
            directional=name.equals("next")||name.equals("back");
            this.size=size;path=PathParser.createPathFromPathData(ArchiveUi.path(name));p.setColor(color);
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(name.equals("review")?3.4f:name.equals("pause")?3:name.equals("check")?2.55f:1.8f);
        }
        @Override public int getIntrinsicWidth(){return size;}
        @Override public int getIntrinsicHeight(){return size;}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public void draw(Canvas c){
            Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);
            if(directional&&getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)c.scale(-1,1,12,12);
            c.drawPath(path,p);c.restore();
        }
    }
}
