// SMS Backup+ Private 3.12.1. Apache-2.0.
package sms.backup.plus.service;

/** Only the producer changes the target. Never use bytes/minute as a congestion
 * signal: a queue can mix tiny texts with multi-megabyte attachments. */
final class UploadPace {
    static final long PROBE=30_000L, SETTLE=60_000L;
    final int cap;
    private int width,verified,failures,slowReadbacks,small,slow;
    private long until;
    private String reason="";
    private boolean probe;
    UploadPace(int ceiling,long now,long remaining){
        cap=Math.max(1,Math.min(UploadPool.MAX,ceiling));
        width=Math.min(2,cap);
        if(remaining>0)hold(1,now+Math.min(remaining,UploadPool.QUIET),"Recovering",true);
    }
    private void reset(){verified=small=slow=slowReadbacks=0;}
    private void hold(int keep,long deadline,String why,boolean retry){
        width=keep;until=deadline;reason=why;probe=retry;reset();
    }
    void loginFailure(int live,long now,boolean limited,boolean temporary){
        if(limited){
            hold(1,now+UploadPool.QUIET,"Gmail limit",true);
        }else if(temporary){
            long delay=Math.min(300_000L,PROBE<<Math.min(4,failures++));
            hold(live,now+delay,"Retrying",true);
        }else{
            // A sign-in, permission or certificate error is not a network retry.
            hold(live,Long.MAX_VALUE,"Extra connection unavailable",false);
        }
    }
    void opened(){failures=0;reset();}
    int desired(long now){
        if(until>0&&now>=until&&verified>0){
            until=0;reason="";
            if(probe)width=Math.min(cap,width+1);
            reset();
        }
        return width;
    }
    void report(TransferMeter meter,int actual){
        meter.lanes(actual,cap==1?"":reason,until);
    }
    // Called after joining the worker, never from an IMAP thread. Missing
    // proofs are not successes. A single long upload must not cut the width.
    void sample(int confirmed,int delayed,long smallMs,long checkMs,long now){
        if(cap==1||until==Long.MAX_VALUE)return;
        verified+=confirmed;
        if(until!=0)return;
        boolean backOff=delayed>0;
        if(checkMs>=0){
            slowReadbacks=checkMs>=4_000?slowReadbacks+1:0;
            backOff|=slowReadbacks>=3;
        }
        if(smallMs>=0){
            if(smallMs>=6_000)slow++;
            if(++small==8){backOff|=slow>=6;small=slow=0;}
        }
        if(backOff){
            hold(Math.max(1,width-1),now+SETTLE,"Adjusting speed",width<=2);
        }else if(width<cap&&verified>=(width==1?8:width==2?16:32)){
            width++;reset();
        }
    }
}
