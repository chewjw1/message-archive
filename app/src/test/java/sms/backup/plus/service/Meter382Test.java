// SMS Backup+ Private 3.8.2. Synthetic data, no network. Apache-2.0.
package sms.backup.plus.service;

import android.app.AlertDialog;
import android.view.View;
import android.widget.TextView;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Meter382Test {
    final AtomicLong now=new AtomicLong();
    final TransferMeter meter=new TransferMeter(now::get);

    @Test public void pendingBytesAreNotReceiptsAndTheRateDecaysWithoutAnotherWrite(){
        assertEquals("—",meter.rate());
        now.set(5000);meter.appended(1500,1048576,true);
        now.set(15000);assertEquals("—",meter.rate());
        now.set(20000);meter.verified(320,5);
        assertEquals("15",meter.rate());
        now.set(59000);meter.verified(400,3);
        now.set(60000);assertEquals("8",meter.rate());
        now.set(65000);assertEquals("0 B/s",meter.snapshot().media);
        now.set(80000);assertEquals("3",meter.rate());
        now.set(119000);assertEquals("0",meter.rate());
    }
    @Test public void averagesAreByOperationAndByteRatesUseTheEntireWindow(){
        now.set(10000);
        meter.prepared(80);meter.prepared(20);meter.refresh(180);
        meter.appended(1500,60*1024*1024,true);
        meter.appended(1000,30*1024*1024,false);
        meter.verified(200,2);meter.lanes(2,true);
        now.set(60000);
        TransferMeter.Snapshot s=meter.snapshot();
        assertEquals("2",s.rate);
        assertEquals("1.50 MiB/s",s.payload);assertEquals("1.00 MiB/s",s.media);
        assertArrayEquals(new String[]{"50 ms","1.25 s","200 ms","180 ms"},s.averages);
        assertEquals(1,s.longest);
        assertTrue(s.limited);
        assertTrue(meter.details().contains("2 connections"));
        meter.lanes(1,false);
        assertFalse(meter.snapshot().limited);
        assertTrue(s.limited);
    }
    @Test public void simultaneousCallbacksPreserveEveryConfirmation()throws Exception{
        ExecutorService pool=Executors.newFixedThreadPool(4);
        now.set(5000);
        try{
            Future<?>[] tasks=new Future<?>[4];
            for(int i=0;i<4;i++)tasks[i]=pool.submit(()->{
                for(int j=0;j<30;j++){
                    meter.prepared(40);meter.appended(80,512,j%2==0);meter.verified(10,1);
                    if(j%5==0)meter.snapshot();
                }
            });
            for(Future<?> task:tasks)task.get(10,TimeUnit.SECONDS);
        }finally{pool.shutdownNow();}
        now.set(60000);
        assertEquals("120",meter.rate());
        assertEquals("1.0 KiB/s",meter.snapshot().payload);
        assertEquals("512 B/s",meter.snapshot().media);
    }
    @Test public void activeCardShowsRecentReceiptsAndDetailsLabelTheRunAverage(){
        Design37Test ui=new Design37Test();
        ui.init();
        try{
            assertEquals("",Backfill.start(ui.app,ui.scope,null,true));
            ui.p.edit().putLong(Backfill.DISPLAY,303).putLong(Backfill.VERIFIED,300).commit();
            Engine.running.set(true);
            Engine.status=Backfill.counts(303,12400,300)+"\n21 uploads/min  ·  ~4 h left\nChecking SMS…";
            now.set(12000);meter.prepared(60);meter.appended(240,24000,true);meter.verified(80,43);
            now.set(60000);meter.lanes(2,false);Transfer.live=meter;
            try(ActivityController<ArchiveActivity> c=Robolectric.buildActivity(ArchiveActivity.class).setup()){
                ArchiveActivity a=c.get();
                assertNotNull(ui.find(a,"43"));
                ui.click(a,"Details");ui.click(a,"Upload speed");
                AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
                View root=dialog.getWindow().getDecorView();
                for(String key:new String[]{"Last 60 seconds","43 saved per minute","Gmail confirmation","2 connections","21 uploads/min"})
                    assertNotNull(key,ui.ui.find(root,TextView.class,key));
                assertNull(ui.ui.find(root,TextView.class,ArchiveSafetyTest.EMAIL));
                dialog.dismiss();
            }
        }finally{Transfer.live=null;ui.reset();}
    }
}
